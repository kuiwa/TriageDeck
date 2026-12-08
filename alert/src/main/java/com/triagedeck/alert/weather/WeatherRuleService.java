package com.triagedeck.alert.weather;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.AbstractFileResolvingResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.core.io.WritableResource;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.triagedeck.alert.domain.Severity;

/**
 * 天气门限规则（v2：高温/低温双区间 + 全局默认 + 城市覆盖）。
 *
 * <p>JSON 结构（写入用）：
 * <pre>{@code
 * {
 *   "version": 2,
 *   "defaults": {
 *     "temperature": {"high": {"LOW":30,...}, "low": {"CRITICAL":-5,...}},
 *     "precipitation": {"high": {"LOW":5,...}}
 *   },
 *   "cities": {"chengdu": {"temperature": {"low": {"CRITICAL": 5}}}}
 * }
 * }</pre>
 *
 * <p>兼容旧的扁平格式 {@code {"temperatureC": {...}, "precipitationMm": {...}}}：视为 defaults 的高温/降水序列，
 * 保存时自动升级为 v2。低温序列允许负值，且必须随级别升高单调不增。
 */
@Component
public class WeatherRuleService {

    private static final Logger log = LoggerFactory.getLogger(WeatherRuleService.class);

    private static final Set<Severity> CONFIGURABLE_SEVERITIES =
            Set.of(Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL);
    private static final List<Severity> ORDERED = List.of(
            Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL);

    private static final String DEFAULT_RULES_LOCATION = "classpath:weather-alert-rules.json";
    private static final String EMPTY_RULES_JSON = """
            {"temperatureC": {}, "precipitationMm": {}}
            """;

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final WeatherProperties properties;

    /** 可变，支持热更新。 */
    private ThresholdPolicy defaults;
    /** 城市覆盖（不含默认值），key 已归一化为小写。 */
    private Map<String, ThresholdPolicy> cityOverrides;

    @Autowired
    public WeatherRuleService(ObjectMapper objectMapper, ResourceLoader resourceLoader,
            WeatherProperties properties) {
        this.objectMapper = objectMapper;
        this.resourceLoader = resourceLoader;
        this.properties = properties;
        applyDocument(loadOrCreateRules());
    }

    /** 测试用：直接指定高温/降水序列（低温为空）。 */
    WeatherRuleService(ObjectMapper objectMapper, Map<Severity, Double> temperatureHigh,
            Map<Severity, Double> precipitationHigh) {
        this(objectMapper, temperatureHigh, Map.of(), precipitationHigh);
    }

    /** 测试用：直接指定三个方向的序列。 */
    WeatherRuleService(ObjectMapper objectMapper, Map<Severity, Double> temperatureHigh,
            Map<Severity, Double> temperatureLow, Map<Severity, Double> precipitationHigh) {
        this.objectMapper = objectMapper;
        this.resourceLoader = null;
        this.properties = null;
        this.defaults = new ThresholdPolicy(
                Map.copyOf(temperatureHigh), Map.copyOf(temperatureLow),
                Map.copyOf(precipitationHigh));
        this.cityOverrides = Map.of();
    }

    /**
     * 读取规则：先读配置路径，不可用时用仓库内默认配置生成一份（ADR-0020）。
     * 文件存在但内容非法时显式失败，不静默降级。
     */
    private JsonNode loadOrCreateRules() {
        Resource configured = resourceLoader.getResource(properties.getRulesFile());
        JsonNode root = readRules(configured);
        if (root != null) {
            return root;
        }
        log.warn("action=weather_rules_unusable file={} fallback={}",
                properties.getRulesFile(), DEFAULT_RULES_LOCATION);
        root = readRules(resourceLoader.getResource(DEFAULT_RULES_LOCATION));
        if (root == null) {
            log.warn("action=weather_rules_default_unavailable file={} fallback=info_only",
                    DEFAULT_RULES_LOCATION);
            return readJson(EMPTY_RULES_JSON);
        }
        persist(configured, root);
        return root;
    }

    private JsonNode readRules(Resource resource) {
        if (!hasUsableContent(resource)) {
            return null;
        }
        try (InputStream input = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            if (root == null) {
                return null;
            }
            if (!root.isObject()) {
                throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
            }
            return root;
        } catch (IOException e) {
            log.warn("action=weather_rules_unreadable file={} error={}",
                    resource.getDescription(), e.getClass().getSimpleName());
            return null;
        }
    }

    /** 文件资源必须是长度大于 0 的普通文件；目录或空文件都视为不可用。 */
    private static boolean hasUsableContent(Resource resource) {
        if (!resource.exists() || !resource.isReadable()) {
            return false;
        }
        if (resource instanceof AbstractFileResolvingResource fileResource) {
            try {
                File file = fileResource.getFile();
                return file.isFile() && file.length() > 0;
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }

    private JsonNode readJson(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (IOException e) {
            throw new IllegalStateException("内置天气规则 JSON 解析失败", e);
        }
    }

    private void persist(Resource resource, JsonNode root) {
        if (!(resource instanceof WritableResource writable)) {
            return;
        }
        try (OutputStream output = writable.getOutputStream()) {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(output, root);
            log.info("action=weather_rules_default_written file={}", properties.getRulesFile());
        } catch (IOException e) {
            log.warn("action=weather_rules_default_write_failed file={} error={}",
                    properties.getRulesFile(), e.getClass().getSimpleName());
        }
    }

    /** 解析并应用一份完整规则文档（v2 或旧扁平格式）。 */
    private void applyDocument(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
        }
        if (root.has("defaults") || root.has("cities") || root.has("version")) {
            this.defaults = readPolicy(root.path("defaults"), "defaults");
            this.cityOverrides = readCities(root.path("cities"));
        } else {
            // 旧扁平格式：temperatureC/precipitationMm 视为默认高温/降水序列
            this.defaults = new ThresholdPolicy(
                    readSeries(root.path("temperatureC"), "temperatureC", Direction.HIGH),
                    Map.of(),
                    readSeries(root.path("precipitationMm"), "precipitationMm", Direction.HIGH));
            this.cityOverrides = Map.of();
        }
    }

    private ThresholdPolicy readPolicy(JsonNode node, String label) {
        if (node.isMissingNode() || node.isNull()) {
            return ThresholdPolicy.empty();
        }
        if (!node.isObject()) {
            throw new IllegalStateException("天气规则 " + label + " 必须是对象");
        }
        JsonNode temperature = node.path("temperature");
        JsonNode precipitation = node.path("precipitation");
        Map<Severity, Double> high = readSeries(temperature.path("high"),
                label + ".temperature.high", Direction.HIGH);
        Map<Severity, Double> low = readSeries(temperature.path("low"),
                label + ".temperature.low", Direction.LOW);
        Map<Severity, Double> precip = readSeries(precipitation.path("high"),
                label + ".precipitation.high", Direction.HIGH);
        return new ThresholdPolicy(high, low, precip);
    }

    private Map<String, ThresholdPolicy> readCities(JsonNode node) {
        if (node.isMissingNode() || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new IllegalStateException("天气规则 cities 必须是对象");
        }
        Map<String, ThresholdPolicy> result = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            String city = entry.getKey() == null ? "" : entry.getKey().strip().toLowerCase(Locale.ROOT);
            if (city.isEmpty()) {
                throw new IllegalStateException("天气规则城市名不能为空");
            }
            result.put(city, readPolicy(entry.getValue(), "cities." + city));
        }
        return Map.copyOf(result);
    }

    /**
     * 读取一组门限。高温序列必须随级别单调不减，低温序列必须随级别单调不增；
     * 温度允许负值，降水不允许为负。
     */
    private static Map<Severity, Double> readSeries(JsonNode node, String label, Direction direction) {
        if (node.isMissingNode() || node.isNull()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new IllegalStateException("天气规则 " + label + " 必须是对象");
        }
        EnumMap<Severity, Double> thresholds = new EnumMap<>(Severity.class);
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            Severity severity;
            try {
                severity = Severity.valueOf(entry.getKey());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("天气规则级别无效: " + entry.getKey(), e);
            }
            JsonNode value = entry.getValue();
            if (!CONFIGURABLE_SEVERITIES.contains(severity) || !value.isNumber()
                    || !Double.isFinite(value.asDouble())) {
                throw new IllegalStateException("天气规则门限无效: " + label + "." + entry.getKey());
            }
            double number = value.asDouble();
            if (label.contains("precipitation") && number < 0) {
                throw new IllegalStateException("降水门限不能小于 0");
            }
            thresholds.put(severity, number);
        }

        Double previous = null;
        for (Severity severity : ORDERED) {
            Double threshold = thresholds.get(severity);
            if (threshold == null) {
                continue;
            }
            if (previous != null) {
                boolean monotonic = direction == Direction.HIGH
                        ? threshold >= previous
                        : threshold <= previous;
                if (!monotonic) {
                    throw new IllegalStateException("天气规则门限必须按严重级别单调"
                            + (direction == Direction.HIGH ? "递增" : "递减") + ": " + label);
                }
            }
            previous = threshold;
        }
        return Map.copyOf(thresholds);
    }

    /**
     * 热更新天气门限（支持 v2 文档与旧扁平格式）。先校验，再落盘，最后替换内存；
     * 文件不可写时仅更新内存，不阻断生效。
     */
    public ObjectNode updateThresholds(JsonNode newRoot) {
        if (newRoot == null || !newRoot.isObject()) {
            throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
        }
        JsonNode document = newRoot.has("defaults") || newRoot.has("version")
                ? newRoot
                : toDocument(newRoot);
        ThresholdPolicy newDefaults;
        Map<String, ThresholdPolicy> newCities;
        if (document.has("defaults") || document.has("cities")) {
            newDefaults = readPolicy(document.path("defaults"), "defaults");
            newCities = readCities(document.path("cities"));
        } else {
            newDefaults = new ThresholdPolicy(
                    readSeries(document.path("temperatureC"), "temperatureC", Direction.HIGH),
                    Map.of(),
                    readSeries(document.path("precipitationMm"), "precipitationMm", Direction.HIGH));
            newCities = cityOverrides;
        }
        ObjectNode result = documentJson(newDefaults, newCities);

        tryWriteToFile(result);

        this.defaults = newDefaults;
        this.cityOverrides = newCities;
        return result;
    }

    /** 旧扁平格式 → v2 文档（默认值来自旧格式，保留已有城市覆盖）。 */
    private ObjectNode toDocument(JsonNode legacy) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", 2);
        ObjectNode defaults = root.putObject("defaults");
        ObjectNode temperature = defaults.putObject("temperature");
        temperature.set("high", legacy.path("temperatureC").deepCopy());
        ObjectNode precipitation = defaults.putObject("precipitation");
        precipitation.set("high", legacy.path("precipitationMm").deepCopy());
        ObjectNode cities = root.putObject("cities");
        cityOverrides.forEach((city, policy) -> cities.set(city, policyToJson(policy)));
        return root;
    }

    private void tryWriteToFile(JsonNode newRoot) {
        if (resourceLoader == null || properties == null) {
            return;
        }
        Resource resource = resourceLoader.getResource(properties.getRulesFile());
        if (!(resource instanceof WritableResource writable)) {
            return;
        }
        try (OutputStream output = writable.getOutputStream()) {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(output, newRoot);
        } catch (IOException e) {
            log.warn("action=weather_rules_write_failed file={} error={}",
                    properties.getRulesFile(), e.getClass().getSimpleName());
        }
    }

    public Evaluation evaluate(JsonNode payload) {
        return evaluate(payload, null);
    }

    /**
     * 按城市生效门限评估观测。高温取「≥ 门限」，低温取「≤ 门限」，
     * 两个方向与降水命中取最严重者。
     */
    public Evaluation evaluate(JsonNode payload, String locationKey) {
        if (payload != null && !payload.isObject()) {
            throw new InvalidWeatherMetricException("payload");
        }
        Double temperatureC = number(payload, "temperatureC");
        Double precipitationMm = number(payload, "precipitation");
        ThresholdPolicy policy = policyFor(locationKey);

        Hit temperature = moreSevere(
                classify(temperatureC, policy.temperatureHigh(), Direction.HIGH),
                classify(temperatureC, policy.temperatureLow(), Direction.LOW));
        Hit precipitation = classify(precipitationMm, policy.precipitationHigh(), Direction.HIGH);
        Hit overall = moreSevere(temperature, precipitation);

        // 展示最终级别对应的门限（即使该指标未触发），便于日报消息直接说明「这个级别意味着什么」。
        Direction preferred = temperature.direction();
        Double temperatureThreshold = thresholdFor(policy, overall.severity(), preferred);
        String temperatureDirection = temperatureThreshold == null ? null : preferred.name();
        Double precipitationThreshold = policy.precipitationHigh().get(overall.severity());
        return new Evaluation(overall.severity(), temperatureC, precipitationMm,
                temperatureThreshold, temperatureDirection, precipitationThreshold);
    }

    /** 城市生效门限（未配置覆盖时返回默认值）。 */
    public ThresholdPolicy policyFor(String locationKey) {
        if (locationKey == null || locationKey.isBlank()) {
            return defaults;
        }
        return cityOverrides.getOrDefault(locationKey.strip().toLowerCase(Locale.ROOT), defaults);
    }

    private static Hit classify(Double value, Map<Severity, Double> thresholds, Direction direction) {
        if (value == null || thresholds.isEmpty()) {
            return Hit.info();
        }
        Severity matched = Severity.INFO;
        Double matchedThreshold = null;
        for (Severity severity : ORDERED) {
            Double threshold = thresholds.get(severity);
            if (threshold == null) {
                continue;
            }
            boolean hit = direction == Direction.HIGH ? value >= threshold : value <= threshold;
            if (hit) {
                matched = severity;
                matchedThreshold = threshold;
            }
        }
        return new Hit(matched, matchedThreshold, direction);
    }

    /** 取某个级别在指定方向上的门限；该方向没有配置时尝试另一个方向。 */
    private static Double thresholdFor(ThresholdPolicy policy, Severity severity, Direction preferred) {
        Double first = preferred == Direction.LOW
                ? policy.temperatureLow().get(severity)
                : policy.temperatureHigh().get(severity);
        if (first != null) {
            return first;
        }
        return preferred == Direction.LOW
                ? policy.temperatureHigh().get(severity)
                : policy.temperatureLow().get(severity);
    }

    private static Hit moreSevere(Hit left, Hit right) {
        return right.severity().isMoreSevereThan(left.severity()) ? right : left;
    }

    /** 对外门限文档（GET /api/weather/rules 与落盘格式一致）。 */
    public ObjectNode documentJson() {
        return documentJson(defaults, cityOverrides);
    }

    private ObjectNode documentJson(ThresholdPolicy defaultPolicy,
            Map<String, ThresholdPolicy> cities) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("version", 2);
        root.set("defaults", policyToJson(defaultPolicy));
        ObjectNode cityNodes = root.putObject("cities");
        cities.forEach((city, policy) -> cityNodes.set(city, policyToJson(policy)));
        return root;
    }

    /** 每个已覆盖城市的生效门限（默认值 + 覆盖）。 */
    public ObjectNode effectiveJson() {
        return effectiveJson(cityOverrides.keySet());
    }

    /** 指定城市集合的生效门限；未配置覆盖的城市返回默认值。 */
    public ObjectNode effectiveJson(java.util.Collection<String> cities) {
        ObjectNode root = objectMapper.createObjectNode();
        for (String city : cities) {
            if (city == null || city.isBlank()) {
                continue;
            }
            String key = city.strip().toLowerCase(Locale.ROOT);
            ThresholdPolicy override = cityOverrides.get(key);
            root.set(key, policyToJson(override == null ? defaults : merged(override)));
        }
        return root;
    }

    private ThresholdPolicy merged(ThresholdPolicy override) {
        return new ThresholdPolicy(
                mergeMap(defaults.temperatureHigh(), override.temperatureHigh()),
                mergeMap(defaults.temperatureLow(), override.temperatureLow()),
                mergeMap(defaults.precipitationHigh(), override.precipitationHigh()));
    }

    private static Map<Severity, Double> mergeMap(Map<Severity, Double> base,
            Map<Severity, Double> override) {
        if (override.isEmpty()) {
            return base;
        }
        EnumMap<Severity, Double> merged = new EnumMap<>(Severity.class);
        merged.putAll(base);
        merged.putAll(override);
        return Map.copyOf(merged);
    }

    private ObjectNode policyToJson(ThresholdPolicy policy) {
        ObjectNode node = objectMapper.createObjectNode();
        ObjectNode temperature = node.putObject("temperature");
        temperature.set("high", toJson(policy.temperatureHigh()));
        temperature.set("low", toJson(policy.temperatureLow()));
        ObjectNode precipitation = node.putObject("precipitation");
        precipitation.set("high", toJson(policy.precipitationHigh()));
        return node;
    }

    private ObjectNode toJson(Map<Severity, Double> thresholds) {
        ObjectNode node = objectMapper.createObjectNode();
        for (Severity severity : ORDERED) {
            Double threshold = thresholds.get(severity);
            if (threshold != null) {
                node.put(severity.name(), threshold);
            }
        }
        return node;
    }

    /** 兼容旧调用方/旧详情页：只返回默认高温与降水序列。 */
    public ObjectNode thresholdsJson() {
        ObjectNode result = objectMapper.createObjectNode();
        result.set("temperatureC", toJson(defaults.temperatureHigh()));
        result.set("precipitationMm", toJson(defaults.precipitationHigh()));
        result.set("temperatureLow", toJson(defaults.temperatureLow()));
        return result;
    }

    private static Double number(JsonNode payload, String field) {
        if (payload == null || payload.path(field).isMissingNode() || payload.path(field).isNull()) {
            return null;
        }
        if (!payload.isObject() || !payload.path(field).isNumber()) {
            throw new InvalidWeatherMetricException(field);
        }
        double value = payload.path(field).asDouble();
        if (!Double.isFinite(value)) {
            throw new InvalidWeatherMetricException(field);
        }
        return value;
    }

    public enum Direction {
        HIGH, LOW
    }

    private record Hit(Severity severity, Double threshold, Direction direction) {
        static Hit info() {
            return new Hit(Severity.INFO, null, Direction.HIGH);
        }
    }

    /** 一组生效门限：高温、低温、降水（仅高温）。 */
    public record ThresholdPolicy(
            Map<Severity, Double> temperatureHigh,
            Map<Severity, Double> temperatureLow,
            Map<Severity, Double> precipitationHigh) {

        static ThresholdPolicy empty() {
            return new ThresholdPolicy(Map.of(), Map.of(), Map.of());
        }
    }

    public record Evaluation(Severity severity, Double temperatureC, Double precipitationMm,
            Double temperatureThreshold, String temperatureDirection,
            Double precipitationThreshold) {

        public boolean hasMeasurement() {
            return temperatureC != null || precipitationMm != null;
        }
    }

    public static class InvalidWeatherMetricException extends RuntimeException {
        public InvalidWeatherMetricException(String field) {
            super("天气指标格式无效: " + field);
        }
    }
}
