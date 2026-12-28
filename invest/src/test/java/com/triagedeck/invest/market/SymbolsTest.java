package com.triagedeck.invest.market;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class SymbolsTest {

    @Test
    void should_normalize_plain_and_prefixed_codes() {
        assertThat(Symbols.normalize("600000")).isEqualTo("sh600000");
        assertThat(Symbols.normalize("000001")).isEqualTo("sz000001");
        assertThat(Symbols.normalize("830001")).isEqualTo("bj830001");
        assertThat(Symbols.normalize("SH600519")).isEqualTo("sh600519");
        assertThat(Symbols.secid("600519")).isEqualTo("1.600519");
        assertThat(Symbols.secid("000001")).isEqualTo("0.000001");
        assertThat(Symbols.normalize("hk00700")).isEqualTo("hk00700");
        assertThat(Symbols.normalize("00700")).isEqualTo("hk00700");
        assertThat(Symbols.normalize("700")).isEqualTo("hk00700");
        assertThat(Symbols.secid("00700")).isEqualTo("116.00700");
    }

    @Test
    void should_reject_invalid_code() {
        assertThatThrownBy(() -> Symbols.normalize("abc")).isInstanceOf(IllegalArgumentException.class);
    }
}
