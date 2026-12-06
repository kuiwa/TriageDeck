package com.triagedeck.alert.weather;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 天气动态配置内存注册表（ADR-0017 §1）。
 * 维护城市 -> 高温门限 / 恢复门限 的映射；添加后立即生效，重启后丢失。
 * 仅用于天气采集与规则判断，不持久化，如需数据库持久化另开 ADR。
 */
@Component
public class WeatherConfigService {

    private static final double DEFAULT_HIGH_THRESHOLD = 38.0;
    private static final double DEFAULT_RECOVER_THRESHOLD = 35.0;

    private final Map<String, CityConfig> configs = new ConcurrentHashMap<>();

    /** 注册或更新一个城市，添加后立即生效。 */
    public void upsert(String location, Double highThreshold, Double recoverThreshold) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("location 不能为空");
        }
        configs.put(location.strip(), new CityConfig(
                location.strip(),
                highThreshold == null ? DEFAULT_HIGH_THRESHOLD : highThreshold,
                recoverThreshold == null ? DEFAULT_RECOVER_THRESHOLD : recoverThreshold));
    }

    /** 获取所有已注册城市；为空时调用方回退到静态配置。 */
    public Set<String> locations() {
        return configs.keySet();
    }

    /** 获取指定城市的配置，不存在则返回 null。 */
    public CityConfig get(String location) {
        return configs.get(location);
    }

    /** 城市配置。 */
    public record CityConfig(String location, double highThreshold, double recoverThreshold) {
    }
}
