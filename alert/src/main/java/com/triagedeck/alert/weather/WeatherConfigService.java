package com.triagedeck.alert.weather;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.WritableResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.annotation.PostConstruct;

/**
 * 天气动态城市注册表（ADR-0017 §1、ADR-0021）。
 * 城市与坐标添加后立即生效；注册结果尽力持久化到 {@code app.weather.registry-file}，
 * 文件不可写时退化为仅内存（日志告警，不影响功能）。注册表为空时回退 {@code app.weather.locations}。
 */
@Component
public class WeatherConfigService {

    private static final Logger log = LoggerFactory.getLogger(WeatherConfigService.class);

    private final Set<String> locations = ConcurrentHashMap.newKeySet();
    private final Map<String, LocationCoordinates> coordinates = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final WeatherProperties properties;
    private final ResourceLoader resourceLoader;

    /** 测试用：无持久化、无外部配置。 */
    public WeatherConfigService() {
        this.objectMapper = null;
        this.properties = null;
        this.resourceLoader = null;
    }

    @Autowired
    public WeatherConfigService(ObjectMapper objectMapper, WeatherProperties properties,
            ResourceLoader resourceLoader) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.resourceLoader = resourceLoader;
    }

    @PostConstruct
    void load() {
        if (objectMapper == null || properties == null || resourceLoader == null) {
            return;
        }
        Resource resource = resourceLoader.getResource(properties.getRegistryFile());
        if (!resource.exists() || !resource.isReadable()) {
            return;
        }
        try (InputStream input = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            JsonNode nodes = root.path("locations");
            if (!nodes.isObject()) {
                log.warn("action=weather_registry_invalid file={}", properties.getRegistryFile());
                return;
            }
            for (Map.Entry<String, JsonNode> entry : nodes.properties()) {
                String key = normalize(entry.getKey());
                locations.add(key);
                JsonNode node = entry.getValue();
                if (node.path("latitude").isNumber() && node.path("longitude").isNumber()) {
                    coordinates.put(key, new LocationCoordinates(
                            node.path("latitude").asDouble(), node.path("longitude").asDouble()));
                }
            }
            log.info("action=weather_registry_loaded file={} count={}",
                    properties.getRegistryFile(), locations.size());
        } catch (Exception e) {
            log.warn("action=weather_registry_unreadable file={} error={}",
                    properties.getRegistryFile(), e.getClass().getSimpleName());
        }
    }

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

    /**
     * 删除城市注册：停止后续采集，但保留该城市已有告警（由每日过期任务清理）。
     * @return 该城市此前是否已注册
     */
    public boolean remove(String location) {
        if (location == null || location.isBlank()) {
            return false;
        }
        String key = normalize(location);
        boolean removed = locations.remove(key);
        coordinates.remove(key);
        if (removed) {
            persist();
        }
        return removed;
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

    /**
     * 注册表非空且不含该城市 → 该城市已被删除，跳过其观测入库/告警。
     * 注册表为空时无法区分「用户删空了」与「从未注册」，按未删除处理（回退静态配置）。
     */
    public boolean excludes(String locationKey) {
        if (locationKey == null || locations.isEmpty()) {
            return false;
        }
        return !locations.contains(normalize(locationKey));
    }

    /** 注册时显式提供的坐标；未提供返回空。 */
    public Optional<LocationCoordinates> registeredCoordinates(String locationKey) {
        if (locationKey == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(coordinates.get(normalize(locationKey)));
    }

    /** 注册表为空时，用静态配置城市生成展示列表（坐标为 null）。 */
    public List<LocationRegistration> fallbackRegistrations() {
        if (properties == null) {
            return List.of();
        }
        List<LocationRegistration> result = new ArrayList<>();
        for (String location : properties.getLocations()) {
            if (location == null || location.isBlank()) {
                continue;
            }
            LocationCoordinates coords = properties.coordinatesOf(location).orElse(null);
            result.add(new LocationRegistration(location.strip().toLowerCase(Locale.ROOT),
                    coords == null ? null : coords.latitude(),
                    coords == null ? null : coords.longitude()));
        }
        result.sort(Comparator.comparing(LocationRegistration::location));
        return List.copyOf(result);
    }

    /** 供管理端点展示的城市列表（按名称排序）。 */
    public List<LocationRegistration> registrations() {
        List<LocationRegistration> result = new ArrayList<>();
        for (String location : locations) {
            LocationCoordinates coords = coordinates.get(location);
            result.add(new LocationRegistration(location,
                    coords == null ? null : coords.latitude(),
                    coords == null ? null : coords.longitude()));
        }
        result.sort(Comparator.comparing(LocationRegistration::location));
        return List.copyOf(result);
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
        persist();
    }

    /** 尽力落盘；没有配置或文件不可写时仅保留内存。 */
    private void persist() {
        if (objectMapper == null || properties == null || resourceLoader == null) {
            return;
        }
        Resource resource = resourceLoader.getResource(properties.getRegistryFile());
        if (!(resource instanceof WritableResource writable)) {
            return;
        }
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode nodes = root.putObject("locations");
        for (String location : locations) {
            ObjectNode node = nodes.putObject(location);
            LocationCoordinates coords = coordinates.get(location);
            if (coords != null) {
                node.put("latitude", coords.latitude());
                node.put("longitude", coords.longitude());
            }
        }
        try (OutputStream output = writable.getOutputStream()) {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(output, root);
        } catch (Exception e) {
            log.warn("action=weather_registry_write_failed file={} error={}",
                    properties.getRegistryFile(), e.getClass().getSimpleName());
        }
    }

    private static String normalize(String location) {
        return location.strip().toLowerCase(Locale.ROOT);
    }

    /** 已注册城市及其显式坐标（未显式提供时为 null）。 */
    public record LocationRegistration(String location, Double latitude, Double longitude) {
    }
}
