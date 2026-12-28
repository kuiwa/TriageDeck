package com.triagedeck.security.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RuntimeConfigInvestUrlTest {

    private static final String ISSUER = "https://app.kevivian.com/realms/triagedeck";

    @Test
    void should_expose_invest_url_only_when_configured() {
        String withInvest = new RuntimeConfigController(ISSUER, false, "triagedeck-guest", "guest",
                "p", "", "", "", "https://invest.kevivian.com/").runtimeConfig().getBody();
        assertThat(withInvest).contains("\"investUrl\":\"https://invest.kevivian.com\"");
        String without = new RuntimeConfigController(ISSUER, false, "triagedeck-guest", "guest",
                "p", "", "", "", "").runtimeConfig().getBody();
        assertThat(without).doesNotContain("investUrl");
    }
}
