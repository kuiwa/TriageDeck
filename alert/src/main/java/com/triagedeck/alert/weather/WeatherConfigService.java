package com.triagedeck.alert.weather;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 天气动态城市注册表（ADR-0017 §1）。
 * 城市列表添加后立即生效，重启后丢失；告警门限由部署 JSON 文件定义。
 */
@Component
public class WeatherConfigService {

    private final Set<String> locations = ConcurrentHashMap.newKeySet();

    /** 注册一个城市，添加后立即生效。 */
    public void upsert(String location) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("location 不能为空");
        }
        locations.add(location.strip());
    }

    /** 获取所有已注册城市；为空时调用方回退到静态配置。 */
    public Set<String> locations() {
        return Set.copyOf(locations);
    }
}
