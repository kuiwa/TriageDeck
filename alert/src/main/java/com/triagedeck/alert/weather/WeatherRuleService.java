package com.triagedeck.alert.weather;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.triagedeck.alert.domain.Severity;

@Component
public class WeatherRuleService {

    private static final Set<String> METRIC_NAMES = Set.of("temperatureC", "precipitationMm");
    private static final Set<Severity> CONFIGURABLE_SEVERITIES =
            Set.of(Severity.LOW, Severity.MEDIUM, Severity.HIGH, Severity.CRITICAL);

    /** 出厂默认门限，规则文件缺失或不可读时回退使用。 */
    private static final String DEFAULT_RULES_JSON = """
            {
              "temperatureC": {
                "LOW": 30,
                "MEDIUM": 35,
                "HIGH": 38,
                "CRITICAL": 40
              },
              "precipitationMm": {
                "LOW": 5,
                "MEDIUM": 10,
                "HIGH": 20,
                "CRITICAL": 50
              }
            }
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
        Map<Severity, Double> temp = Map.of();
        Map<Severity, Double> precip = Map.of();
        try {
            Resource resource = resourceLoader.getResource(properties.getRulesFile());
            if (resource.exists()) {
                try (InputStream input = resource.getInputStream()) {
                    JsonNode root = objectMapper.readTree(input);
                    if (root == null || !root.isObject()) {
                        throw new IllegalStateException("天气规则 JSON 顶层必须是对象");
                    }
                    for (Map.Entry<String, JsonNode> entry : root.properties()) {
                        if (!METRIC_NAMES.contains(entry.getKey())) {
                            throw new IllegalStateException("天气规则包含未知指标: " + entry.getKey());
                        }
                    }
                    temp = readThresholds(root.path("temperatureC"), "temperatureC");
                    precip = readThresholds(root.path("precipitationMm"), "precipitationMm");
                }
            } else {
                // 文件不存在：回退默认配置，不抛异常，启动继续。
                JsonNode root = objectMapper.readTree(DEFAULT_RULES_JSON);
                temp = readThresholds(root.path("temperatureC"), "temperatureC");
                precip = readThresholds(root.path("precipitationMm"), "precipitationMm");
            }
        } catch (IOException e) {
            // 读取失败：回退默认配置，不抛异常，启动继续。
            try {
                JsonNode root = objectMapper.readTree(DEFAULT_RULES_JSON);
                temp = readThresholds(root.path("temperatureC"), "temperatureC");
                precip = readThresholds(root.path("precipitationMm"), "precipitationMm");
            } catch (IOException ex) {
                throw new IllegalStateException("默认天气规则 JSON 解析失败", ex);
            }
        }
        this.temperatureThresholds = temp;
        this.precipitationThresholds = precip;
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
     * 尝试将新规则写入规则文件。若资源为 {@link File}（即 file: 路径）则写入磁盘；
     * 否则（如 classpath 内资源）跳过文件写入，仅更新内存。
     */
    private void tryWriteToFile(JsonNode newRoot) {
        try {
            Resource resource = resourceLoader.getResource(properties.getRulesFile());
            if (resource instanceof File file) {
                ObjectNode pretty = objectMapper.createObjectNode();
                pretty.set("temperatureC", toJson(readThresholds(newRoot.path("temperatureC"), "temperatureC")));
                pretty.set("precipitationMm", toJson(readThresholds(newRoot.path("precipitationMm"), "precipitationMm")));
                objectMapper.writerWithDefaultPrettyPrinter().writeValue(file, pretty);
            }
        } catch (IOException e) {
            // 文件写入失败，仅更新内存，不阻断生效。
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
