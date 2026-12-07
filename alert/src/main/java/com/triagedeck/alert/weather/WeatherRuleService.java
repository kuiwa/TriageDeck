package com.triagedeck.alert.weather;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.List;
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

@Component
public class WeatherRuleService {

    private static final Logger log = LoggerFactory.getLogger(WeatherRuleService.class);

    private static final Set<String> METRIC_NAMES = Set.of("temperatureC", "precipitationMm");
    private static final Set<Severity> CONFIGURABLE_SEVERITIES =
            Set.of(Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL);

    /**
     * 仓库内默认配置（随镜像发布）。外部配置缺失时以它为模板生成服务器配置，
     * 避免把同一套默认值在代码里再抄一份（AGENTS.md §10）。
     */
    private static final String DEFAULT_RULES_LOCATION = "classpath:weather-alert-rules.json";

    /** 连默认配置都不可用时的最后兜底：全 INFO，保证应用能启动。 */
    private static final String EMPTY_RULES_JSON = """
            {"temperatureC": {}, "precipitationMm": {}}
            """;

    private final ObjectMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final WeatherProperties properties;
    /** 可变，支持热更新。 */
    private Map<Severity, Double> temperatureThresholds;
    /** 可变，支持热更新。 */
    private Map<Severity, Double> precipitationThresholds;

    @Autowired
    public WeatherRuleService(ObjectMapper objectMapper, ResourceLoader resourceLoader,
            WeatherProperties properties) {
        this.objectMapper = objectMapper;
        this.resourceLoader = resourceLoader;
        this.properties = properties;
        JsonNode root = loadOrCreateRules();
        this.temperatureThresholds = readThresholds(root.path("temperatureC"), "temperatureC");
        this.precipitationThresholds = readThresholds(root.path("precipitationMm"), "precipitationMm");
    }

    /**
     * 读取规则：先读配置指定的路径，不可用时用仓库内默认配置生成一份（ADR-0020）。
     * 文件存在但内容非法（未知指标、级别无效、门限不单调）依然显式失败，不静默降级。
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

    /** @return 解析后的规则；缺失、为空、是目录或不可读时返回 {@code null} */
    private JsonNode readRules(Resource resource) {
        if (!hasUsableContent(resource)) {
            return null;
        }
        try (InputStream input = resource.getInputStream()) {
            JsonNode root = objectMapper.readTree(input);
            if (root == null) {
                return null;
            }
            validateMetricNames(root);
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

    /** 尽力把默认规则落到配置路径，供运维直接编辑；只读挂载或 classpath 资源写入失败不阻断启动。 */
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

    private static void validateMetricNames(JsonNode root) {
        if (!root.isObject()) {
            throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
        }
        for (Map.Entry<String, JsonNode> entry : root.properties()) {
            if (!METRIC_NAMES.contains(entry.getKey())) {
                throw new IllegalStateException("天气规则包含未知指标: " + entry.getKey());
            }
        }
    }

    WeatherRuleService(ObjectMapper objectMapper, Map<Severity, Double> temperatureThresholds,
            Map<Severity, Double> precipitationThresholds) {
        this.objectMapper = objectMapper;
        this.resourceLoader = null;
        this.properties = null;
        this.temperatureThresholds = Map.copyOf(temperatureThresholds);
        this.precipitationThresholds = Map.copyOf(precipitationThresholds);
    }

    /**
     * 热更新天气门限。先校验新门限合法性，再尝试写入规则文件，文件不可写时仅更新内存。
     * 更新后立即生效，无需重启。
     *
     * @param newRoot 新的完整规则 JSON 节点
     * @return 更新后的完整规则 JSON 节点
     * @throws IllegalStateException 门限校验失败
     */
    public ObjectNode updateThresholds(JsonNode newRoot) {
        if (newRoot == null || !newRoot.isObject()) {
            throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
        }
        for (Map.Entry<String, JsonNode> entry : newRoot.properties()) {
            if (!METRIC_NAMES.contains(entry.getKey())) {
                throw new IllegalStateException("天气规则包含未知指标: " + entry.getKey());
            }
        }
        Map<Severity, Double> temp = readThresholds(newRoot.path("temperatureC"), "temperatureC");
        Map<Severity, Double> precip = readThresholds(newRoot.path("precipitationMm"), "precipitationMm");

        // 尝试持久化到文件；文件不可写时仅更新内存，不阻断生效。
        tryWriteToFile(newRoot);

        this.temperatureThresholds = temp;
        this.precipitationThresholds = precip;
        return thresholdsJson();
    }

    /**
     * 尝试将新规则写入规则文件。文件路径可写时落盘（不存在则创建），
     * 只读挂载或 classpath 内资源写入失败时仅更新内存，不阻断生效。
     */
    private void tryWriteToFile(JsonNode newRoot) {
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
        if (payload != null && !payload.isObject()) {
            throw new InvalidWeatherMetricException("payload");
        }
        Double temperatureC = number(payload, "temperatureC");
        Double precipitationMm = number(payload, "precipitation");
        Severity severity = classify(temperatureC, temperatureThresholds);
        Severity precipitationSeverity = classify(precipitationMm, precipitationThresholds);
        if (precipitationSeverity.isMoreSevereThan(severity)) {
            severity = precipitationSeverity;
        }
        return new Evaluation(severity, temperatureC, precipitationMm);
    }

    public ObjectNode thresholdsJson() {
        ObjectNode result = objectMapper.createObjectNode();
        result.set("temperatureC", toJson(temperatureThresholds));
        result.set("precipitationMm", toJson(precipitationThresholds));
        return result;
    }

    private ObjectNode toJson(Map<Severity, Double> thresholds) {
        ObjectNode node = objectMapper.createObjectNode();
        for (Severity severity : orderedSeverities()) {
            Double threshold = thresholds.get(severity);
            if (threshold != null) {
                node.put(severity.name(), threshold);
            }
        }
        return node;
    }

    private static Map<Severity, Double> readThresholds(JsonNode node, String metric) {
        if (node.isMissingNode()) {
            return Map.of();
        }
        if (!node.isObject()) {
            throw new IllegalStateException("天气规则 " + metric + " 必须是对象");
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
                throw new IllegalStateException("天气规则门限无效: " + metric + "." + entry.getKey());
            }
            if (metric.equals("precipitationMm") && value.asDouble() < 0) {
                throw new IllegalStateException("降水门限不能小于 0");
            }
            thresholds.put(severity, value.asDouble());
        }
        Double previous = null;
        for (Severity severity : orderedSeverities()) {
            Double threshold = thresholds.get(severity);
            if (threshold != null && previous != null && threshold < previous) {
                throw new IllegalStateException("天气规则门限必须按严重级别单调递增: " + metric);
            }
            if (threshold != null) {
                previous = threshold;
            }
        }
        return Map.copyOf(thresholds);
    }

    private static Severity classify(Double value, Map<Severity, Double> thresholds) {
        if (value == null) {
            return Severity.INFO;
        }
        Severity matched = Severity.INFO;
        for (Severity severity : orderedSeverities()) {
            Double threshold = thresholds.get(severity);
            if (threshold != null && value >= threshold) {
                matched = severity;
            }
        }
        return matched;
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

    private static List<Severity> orderedSeverities() {
        return List.of(Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL);
    }

    public record Evaluation(Severity severity, Double temperatureC, Double precipitationMm) {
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
