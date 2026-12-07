package com.triagedeck.alert.weather;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * 天气动态城市注册表（ADR-0017 §1）。
 * 城市与坐标添加后立即生效，重启后丢失；未显式提供坐标的城市使用 {@code app.weather.coordinates}。
 */
@Component
public class WeatherConfigService {

    private final Set<String> locations = ConcurrentHashMap.newKeySet();
    private final Map<String, LocationCoordinates> coordinates = new ConcurrentHashMap<>();

    /** 注册一个城市，坐标取自 {@code app.weather.coordinates}。 */
    public void upsert(String location) {
        register(location, null);
    }

    /** 注册一个城市并显式提供坐标；两者必须同时给出。 */
    public void upsert(String location, Double latitude, Double longitude) {
        if ((latitude == null) != (longitude == null)) {
            throw new IllegalArgumentException("latitude 与 longitude 必须同时提供");
        }
        register(location, latitude == null ? null : new LocationCoordinates(latitude, longitude));
    }

    /** 获取所有已注册城市；为空时调用方应回退到静态配置。 */
    public Set<String> locations() {
        return Set.copyOf(locations);
    }

    /** 注册城市为空时回退静态配置的城市列表。 */
    public Set<String> effectiveLocations(List<String> configuredLocations) {
        Set<String> registered = locations();
        if (!registered.isEmpty()) {
            return registered;
        }
        return configuredLocations == null ? Set.of() : Set.copyOf(configuredLocations);
    }

    /** 注册时显式提供的坐标；未提供返回空。 */
    public Optional<LocationCoordinates> registeredCoordinates(String locationKey) {
        if (locationKey == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(coordinates.get(normalize(locationKey)));
    }

    private void register(String location, LocationCoordinates coords) {
        if (location == null || location.isBlank()) {
            throw new IllegalArgumentException("location 不能为空");
        }
        String key = normalize(location);
        locations.add(key);
        if (coords != null) {
            coordinates.put(key, coords);
        }
    }

    private static String normalize(String location) {
        return location.strip().toLowerCase(Locale.ROOT);
    }
}
