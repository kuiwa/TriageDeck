package com.triagedeck.invest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.triagedeck.invest.domain.InvestException;

class PortfolioCalculatorTest {

    private static PortfolioCalculator.Calc calc(String qty, String avg, String realized) {
        return new PortfolioCalculator.Calc(new BigDecimal(qty), new BigDecimal(avg), new BigDecimal(realized));
    }

    @Test
    void should_average_cost_when_buying_twice() {
        PortfolioCalculator.Calc first = PortfolioCalculator.buy(calc("0", "0", "0"),
                new BigDecimal("100"), new BigDecimal("10"), new BigDecimal("5"));
        assertThat(first.quantity()).isEqualByComparingTo("100");
        assertThat(first.avgCost()).isEqualByComparingTo("10.0500");

        PortfolioCalculator.Calc second = PortfolioCalculator.buy(first,
                new BigDecimal("100"), new BigDecimal("12"), new BigDecimal("5"));
        assertThat(second.quantity()).isEqualByComparingTo("200");
        assertThat(second.avgCost()).isEqualByComparingTo("11.0500");
    }

    @Test
    void should_realize_profit_when_selling_part() {
        PortfolioCalculator.Calc sold = PortfolioCalculator.sell(calc("200", "11.0500", "0"),
                new BigDecimal("100"), new BigDecimal("13"), new BigDecimal("5"));
        assertThat(sold.quantity()).isEqualByComparingTo("100");
        assertThat(sold.avgCost()).isEqualByComparingTo("11.0500");
        assertThat(sold.realizedPnl()).isEqualByComparingTo("190.0000");
    }

    @Test
    void should_reject_sell_more_than_position() {
        assertThatThrownBy(() -> PortfolioCalculator.sell(calc("100", "10", "0"),
                new BigDecimal("101"), new BigDecimal("10"), BigDecimal.ZERO))
                .isInstanceOf(InvestException.class);
    }

    @Test
    void should_reject_same_quantity_adjust() {
        assertThatThrownBy(() -> PortfolioCalculator.adjust(calc("100", "10", "0"),
                new BigDecimal("100"), new BigDecimal("10")))
                .isInstanceOf(InvestException.class);
    }

    @Test
    void should_add_dividend_to_realized_pnl_without_changing_quantity() {
        PortfolioCalculator.Calc result = PortfolioCalculator.dividend(calc("1000", "1.00", "5"), new BigDecimal("50"));
        assertThat(result.quantity()).isEqualByComparingTo("1000");
        assertThat(result.avgCost()).isEqualByComparingTo("1.00");
        assertThat(result.realizedPnl()).isEqualByComparingTo("55");
        PortfolioCalculator.Calc reversed = PortfolioCalculator.reverseDividend(result, new BigDecimal("50"));
        assertThat(reversed.realizedPnl()).isEqualByComparingTo("5");
    }

    @Test
    void should_reject_dividend_without_position() {
        assertThatThrownBy(() -> PortfolioCalculator.dividend(calc("0", "0", "0"), new BigDecimal("10")))
                .isInstanceOf(InvestException.class);
        assertThatThrownBy(() -> PortfolioCalculator.dividend(calc("100", "1", "0"), BigDecimal.ZERO))
                .isInstanceOf(InvestException.class);
    }

    @Test
    void should_clear_average_cost_when_position_closed() {
        PortfolioCalculator.Calc closed = PortfolioCalculator.adjust(calc("100", "10", "0"),
                BigDecimal.ZERO, BigDecimal.ZERO);
        assertThat(closed.quantity()).isEqualByComparingTo("0");
        assertThat(closed.avgCost()).isEqualByComparingTo("0");
    }
}
