package com.triagedeck.invest.service;

import java.math.BigDecimal;

import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.provider.Quote;

public final class RuleEvaluator {

    private RuleEvaluator() {
    }

    public record Result(boolean triggered, String reason) {
    }

    public static Result evaluate(InvestRecords.Rule rule, Quote quote,
                                  InvestRecords.Position position) {
        if (rule == null || quote == null || quote.price() == null) {
            return new Result(false, "");
        }
        BigDecimal price = quote.price();
        BigDecimal threshold = rule.threshold();
        return switch (rule.ruleType()) {
            case "DAILY_CHANGE_PCT" -> {
                BigDecimal pct = quote.changePct() == null ? BigDecimal.ZERO : quote.changePct();
                boolean hit = threshold.signum() >= 0
                        ? pct.compareTo(threshold) >= 0 || pct.compareTo(threshold.negate()) <= 0
                        : pct.compareTo(threshold) <= 0 || pct.compareTo(threshold.negate()) >= 0;
                yield new Result(hit, "日涨跌幅 " + pct.stripTrailingZeros().toPlainString()
                        + "% 触发阈值 " + threshold.stripTrailingZeros().toPlainString() + "%");
            }
            case "PRICE_ABOVE" -> new Result(price.compareTo(threshold) >= 0,
                    quote.name() + " 现价 " + price.stripTrailingZeros().toPlainString()
                            + " 达到上限 " + threshold.stripTrailingZeros().toPlainString());
            case "PRICE_BELOW" -> new Result(price.compareTo(threshold) <= 0,
                    quote.name() + " 现价 " + price.stripTrailingZeros().toPlainString()
                            + " 跌破下限 " + threshold.stripTrailingZeros().toPlainString());
            case "PROFIT_PCT_ABOVE", "PROFIT_PCT_BELOW" -> {
                if (position == null || position.quantity().signum() <= 0
                        || position.avgCost().signum() <= 0) {
                    yield new Result(false, "");
                }
                BigDecimal pnlPct = price.subtract(position.avgCost())
                        .multiply(BigDecimal.valueOf(100))
                        .divide(position.avgCost(), 2, java.math.RoundingMode.HALF_UP);
                boolean hit = "PROFIT_PCT_ABOVE".equals(rule.ruleType())
                        ? pnlPct.compareTo(threshold) >= 0 : pnlPct.compareTo(threshold) <= 0;
                yield new Result(hit, "持仓盈亏 " + pnlPct.toPlainString()
                        + "% 触发阈值 " + threshold.stripTrailingZeros().toPlainString() + "%");
            }
            default -> new Result(false, "");
        };
    }
}
