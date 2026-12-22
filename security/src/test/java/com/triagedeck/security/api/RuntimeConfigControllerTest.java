package com.triagedeck.security.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 游客凭据只应下发给浏览器（公开的只读演示账号），未启用或未配置密码时必须隐藏入口。
 */
class RuntimeConfigControllerTest {

    private static final String ISSUER = "https://app.kevivian.com/realms/triagedeck";

    private static String body(boolean enabled, String password) {
        return body(enabled, password, "");
    }

    private static String body(boolean enabled, String password, String homeUrl) {
        return body(enabled, password, homeUrl, "");
    }

    private static String body(boolean enabled, String password, String homeUrl, String learnUrl) {
        return body(enabled, password, homeUrl, learnUrl, "");
    }

    private static String body(
            boolean enabled, String password, String homeUrl, String learnUrl, String retailUrl) {
        return new RuntimeConfigController(ISSUER, enabled,
                "triagedeck-guest", "guest", password, homeUrl, learnUrl, retailUrl)
                .runtimeConfig().getBody();
    }

    @Test
    void should_expose_retail_url_only_when_configured() {
        assertThat(body(true, "p", "", "", "https://retail.kevivian.com/"))
                .contains("\"retailUrl\":\"https://retail.kevivian.com\"");
        assertThat(body(true, "p")).doesNotContain("retailUrl");
    }

    @Test
    void should_expose_guest_credentials_when_enabled() {
        String body = body(true, "change-me-guest");
        assertThat(body).contains("\"keycloakUrl\":\"https://app.kevivian.com\"");
        assertThat(body).contains("\"guest\":{");
        assertThat(body).contains("\"clientId\":\"triagedeck-guest\"");
        assertThat(body).contains("\"username\":\"guest\"");
        assertThat(body).contains("\"password\":\"change-me-guest\"");
    }

    @Test
    void should_expose_learn_url_only_when_configured() {
        assertThat(body(true, "p", "", "https://learn.kevivian.com/"))
                .contains("\"learnUrl\":\"https://learn.kevivian.com\"");
        assertThat(body(true, "p", "")).doesNotContain("learnUrl");
    }

    @Test
    void should_hide_guest_when_disabled() {
        assertThat(body(false, "change-me-guest")).doesNotContain("\"guest\"");
    }

    @Test
    void should_hide_guest_when_password_blank() {
        assertThat(body(true, "")).doesNotContain("\"guest\"");
        assertThat(body(true, "   ")).doesNotContain("\"guest\"");
    }

    @Test
    void should_escape_quotes_in_guest_password() {
        String body = body(true, "pa\"ss\\word");
        assertThat(body).contains("\"password\":\"pa\\\"ss\\\\word\"");
    }

    @Test
    void should_expose_home_url_when_configured() {
        String body = body(true, "change-me-guest", "https://kevivian.com/");
        assertThat(body).contains("\"homeUrl\":\"https://kevivian.com\"");
    }

    @Test
    void should_omit_home_url_when_blank() {
        assertThat(body(true, "change-me-guest")).doesNotContain("\"homeUrl\"");
        assertThat(body(true, "change-me-guest", "   ")).doesNotContain("\"homeUrl\"");
    }
}
