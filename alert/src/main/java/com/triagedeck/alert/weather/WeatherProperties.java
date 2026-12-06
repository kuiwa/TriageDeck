package com.triagedeck.alert.weather;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import jakarta.validation.constraints.NotEmpty;

/**
 * 天气采集类型化配置（02b-contract.md §0.6）。
 * 绑定地点、门限文件、开关、周期、超时与重试；禁止任意目标 URL，地点与 Open-Meteo 主机固定。
 */
@Component
@ConfigurationProperties(prefix = "app.weather")
public class WeatherProperties {

    private boolean enabled;
    @NotEmpty
    private List<String> locations = List.of("chengdu", "beijing");
    private String rulesFile = "classpath:weather-alert-rules.json";
    private Duration pollInterval = Duration.ofMinutes(5);
    private Duration requestTimeout = Duration.ofSeconds(10);
    private int maxRetries = 2;
    private int collectionRetentionDays = 7;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getLocations() {
        return locations;
    }

    public void setLocations(List<String> locations) {
        this.locations = locations;
    }

    public String getRulesFile() {
        return rulesFile;
    }

    public void setRulesFile(String rulesFile) {
        this.rulesFile = rulesFile;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    public Duration getRequestTimeout() {
        return requestTimeout;
    }

    public void setRequestTimeout(Duration requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public int getCollectionRetentionDays() {
        return collectionRetentionDays;
    }

    public void setCollectionRetentionDays(int collectionRetentionDays) {
        this.collectionRetentionDays = collectionRetentionDays;
    }
}
