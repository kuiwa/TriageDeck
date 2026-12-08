package com.triagedeck.alert.weather;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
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
    /** 城市注册表 JSON；文件不可写时退化为仅内存（ADR-0021）。 */
    private String registryFile = "file:./weather/weather-registry.json";
    private Duration pollInterval = Duration.ofMinutes(5);
    private Duration requestTimeout = Duration.ofSeconds(10);
    private int maxRetries = 2;
    private int collectionRetentionDays = 7;
    private Map<String, String> coordinates = new LinkedHashMap<>(Map.of(
            "chengdu", "30.5728,104.0668",
            "beijing", "39.9042,116.4074"));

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

    public String getRegistryFile() {
        return registryFile;
    }

    public void setRegistryFile(String registryFile) {
        this.registryFile = registryFile;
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

    /** 城市 -> "纬度,经度"；注册城市未显式提供坐标时使用。 */
    public Map<String, String> getCoordinates() {
        return coordinates;
    }

    public void setCoordinates(Map<String, String> coordinates) {
        this.coordinates = coordinates;
    }

    /** 查找城市坐标；未配置返回空。格式非法视为配置错误，直接抛出。 */
    public Optional<LocationCoordinates> coordinatesOf(String locationKey) {
        if (locationKey == null || locationKey.isBlank()) {
            return Optional.empty();
        }
        String key = locationKey.strip().toLowerCase(Locale.ROOT);
        String raw = coordinates.get(key);
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.of(parse(key, raw));
    }

    /** 启动时校验坐标配置格式与范围，坏配置不带到运行期。 */
    @PostConstruct
    void validateCoordinates() {
        coordinates.forEach(this::parse);
    }

    private LocationCoordinates parse(String city, String raw) {
        String[] parts = raw == null ? new String[0] : raw.split(",");
        if (parts.length != 2) {
            throw new IllegalStateException(
                    "app.weather.coordinates." + city + " 必须是 \"纬度,经度\"，实际: " + raw);
        }
        try {
            return new LocationCoordinates(
                    Double.parseDouble(parts[0].trim()),
                    Double.parseDouble(parts[1].trim()));
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "app.weather.coordinates." + city + " 必须是 \"纬度,经度\"，实际: " + raw, e);
        }
    }
}
