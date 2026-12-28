package com.triagedeck.invest.config;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.invest")
public class InvestProperties {

    private String siteUrl = "";
    private String secretKey = "";
    private Quote quote = new Quote();
    private Keycloak keycloak = new Keycloak();

    public String getSiteUrl() {
        return siteUrl;
    }

    public void setSiteUrl(String siteUrl) {
        this.siteUrl = siteUrl;
    }

    public String getSecretKey() {
        return secretKey;
    }

    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public Quote getQuote() {
        return quote;
    }

    public void setQuote(Quote quote) {
        this.quote = quote;
    }

    public Keycloak getKeycloak() {
        return keycloak;
    }

    public void setKeycloak(Keycloak keycloak) {
        this.keycloak = keycloak;
    }

    public static class Quote {
        private boolean enabled = true;
        private List<String> providerOrder = List.of("tencent", "eastmoney", "sina");
        private int providerDownSeconds = 300;
        private Duration pollInterval = Duration.ofSeconds(5);
        private Duration cacheTtl = Duration.ofSeconds(30);
        private Duration requestTimeout = Duration.ofSeconds(5);
        private int historyDays = 3650;
        private int minuteRetentionDays = 30;
        private int contextMaxChars = 48000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public List<String> getProviderOrder() {
            return providerOrder;
        }

        public void setProviderOrder(List<String> providerOrder) {
            this.providerOrder = providerOrder;
        }

        public Duration getPollInterval() {
            return pollInterval;
        }

        public void setPollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
        }

        public Duration getCacheTtl() {
            return cacheTtl;
        }

        public void setCacheTtl(Duration cacheTtl) {
            this.cacheTtl = cacheTtl;
        }

        public int getProviderDownSeconds() {
            return providerDownSeconds;
        }

        public void setProviderDownSeconds(int providerDownSeconds) {
            this.providerDownSeconds = providerDownSeconds;
        }

        public Duration getRequestTimeout() {
            return requestTimeout;
        }

        public void setRequestTimeout(Duration requestTimeout) {
            this.requestTimeout = requestTimeout;
        }

        public int getHistoryDays() {
            return historyDays;
        }

        public void setHistoryDays(int historyDays) {
            this.historyDays = historyDays;
        }

        public int getMinuteRetentionDays() {
            return minuteRetentionDays;
        }

        public void setMinuteRetentionDays(int minuteRetentionDays) {
            this.minuteRetentionDays = minuteRetentionDays;
        }

        public int getContextMaxChars() {
            return contextMaxChars;
        }

        public void setContextMaxChars(int contextMaxChars) {
            this.contextMaxChars = contextMaxChars;
        }
    }

    public static class Keycloak {
        private String baseUrl = "http://localhost:8081";
        private String realm = "triagedeck";
        private String clientId = "triagedeck-invest-provisioner";
        private String clientSecret = "";

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getRealm() {
            return realm;
        }

        public void setRealm(String realm) {
            this.realm = realm;
        }

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }
    }
}
