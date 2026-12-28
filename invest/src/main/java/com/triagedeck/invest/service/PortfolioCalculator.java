package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.triagedeck.invest.domain.InvestException;

public final class PortfolioCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PortfolioCalculator() {
    }

    public record Calc(BigDecimal quantity, BigDecimal avgCost, BigDecimal realizedPnl) {
    }

    public static Calc buy(Calc current, BigDecimal quantity, BigDecimal price, BigDecimal fee) {
        requirePositive(quantity, "买入数量必须大于 0");
        requireNonNegative(price, "买入价格不能为负");
        requireNonNegative(fee, "手续费不能为负");
        BigDecimal newQty = current.quantity().add(quantity);
        BigDecimal totalCost = current.quantity().multiply(current.avgCost())
                .add(quantity.multiply(price)).add(fee);
        BigDecimal avg = totalCost.divide(newQty, 4, RoundingMode.HALF_UP);
        return new Calc(newQty, avg, current.realizedPnl());
    }

    public static Calc sell(Calc current, BigDecimal quantity, BigDecimal price, BigDecimal fee) {
        requirePositive(quantity, "卖出数量必须大于 0");
        requireNonNegative(price, "卖出价格不能为负");
        requireNonNegative(fee, "手续费不能为负");
        if (quantity.compareTo(current.quantity()) > 0) {
            throw InvestException.validation("卖出数量超过当前持仓");
        }
        BigDecimal proceeds = quantity.multiply(price).subtract(fee);
        BigDecimal cost = quantity.multiply(current.avgCost());
        BigDecimal realized = current.realizedPnl().add(proceeds.subtract(cost));
        BigDecimal newQty = current.quantity().subtract(quantity);
        BigDecimal avg = newQty.signum() == 0 ? BigDecimal.ZERO : current.avgCost();
        return new Calc(newQty, avg, realized);
    }

    public static Calc adjust(Calc current, BigDecimal targetQuantity, BigDecimal price) {
        requireNonNegative(targetQuantity, "目标数量不能为负");
        if (targetQuantity.compareTo(current.quantity()) == 0) {
            throw InvestException.validation("目标数量与当前持仓相同");
        }
        BigDecimal avg;
        if (targetQuantity.signum() == 0) {
            avg = BigDecimal.ZERO;
        } else if (current.avgCost().signum() > 0) {
            avg = current.avgCost();
        } else {
            avg = price == null ? BigDecimal.ZERO : price.max(BigDecimal.ZERO);
        }
        return new Calc(targetQuantity, avg, current.realizedPnl());
    }

    /** 分红：持仓数量与成本不变，分红金额计入已实现盈亏（从而计入总盈亏）。 */
    public static Calc dividend(Calc current, BigDecimal cashAmount) {
        requirePositive(cashAmount, "分红金额必须大于 0");
        if (current.quantity().signum() <= 0) {
            throw InvestException.validation("当前没有持仓，无法记录分红");
        }
        return new Calc(current.quantity(), current.avgCost(),
                current.realizedPnl().add(cashAmount));
    }

    /** 撤销分红：扣回已计入的已实现盈亏。 */
    public static Calc reverseDividend(Calc current, BigDecimal cashAmount) {
        return new Calc(current.quantity(), current.avgCost(),
                current.realizedPnl().subtract(cashAmount));
    }

    public static BigDecimal pct(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return numerator.multiply(HUNDRED).divide(denominator, 2, RoundingMode.HALF_UP);
    }

    public static void requirePositive(BigDecimal value, String message) {
        if (value == null || value.signum() <= 0) {
            throw InvestException.validation(message);
        }
    }

    public static void requireNonNegative(BigDecimal value, String message) {
        if (value != null && value.signum() < 0) {
            throw InvestException.validation(message);
        }
    }
}
