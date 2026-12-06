package com.triagedeck.alert.weather;

import java.io.IOException;
import java.io.InputStream;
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

    private final ObjectMapper objectMapper;
    private final Map<Severity, Double> temperatureThresholds;
    private final Map<Severity, Double> precipitationThresholds;

    @Autowired
    public WeatherRuleService(ObjectMapper objectMapper, ResourceLoader resourceLoader,
            WeatherProperties properties) {
        this.objectMapper = objectMapper;
        Resource resource = resourceLoader.getResource(properties.getRulesFile());
        if (!resource.exists()) {
            throw new IllegalStateException("天气规则文件不存在: " + properties.getRulesFile());
        }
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
            temperatureThresholds = readThresholds(root.path("temperatureC"), "temperatureC");
            precipitationThresholds = readThresholds(root.path("precipitationMm"), "precipitationMm");
        } catch (IOException e) {
            throw new IllegalStateException("天气规则 JSON 读取失败: " + properties.getRulesFile(), e);
        }
    }

    WeatherRuleService(ObjectMapper objectMapper, Map<Severity, Double> temperatureThresholds,
            Map<Severity, Double> precipitationThresholds) {
        this.objectMapper = objectMapper;
        this.temperatureThresholds = Map.copyOf(temperatureThresholds);
        this.precipitationThresholds = Map.copyOf(precipitationThresholds);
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
