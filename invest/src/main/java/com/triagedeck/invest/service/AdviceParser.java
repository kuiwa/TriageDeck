package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Component
public class AdviceParser {

    private static final Set<String> ACTIONS = Set.of("BUY", "SELL", "HOLD", "WATCH", "AVOID");
    private static final String DEFAULT_DISCLAIMER = NotificationService.DISCLAIMER;

    private final ObjectMapper objectMapper;

    public AdviceParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public Parsed parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String json = extractJson(raw);
        if (json == null) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            String action = node.path("action").asText("").trim().toUpperCase();
            if (!ACTIONS.contains(action)) {
                return null;
            }
            BigDecimal confidence = parseConfidence(node.path("confidence"));
            String summary = node.path("summary").asText("").trim();
            if (summary.isEmpty()) {
                return null;
            }
            String disclaimer = node.path("disclaimer").asText("").trim();
            return new Parsed(action, confidence, summary, textList(node.path("reasons")),
                    textList(node.path("risks")), disclaimer.isEmpty() ? DEFAULT_DISCLAIMER : disclaimer,
                    node.path("longTermView").asText("").trim(),
                    node.path("midTermView").asText("").trim(),
                    node.path("shortTermView").asText("").trim());
        } catch (Exception exception) {
            return null;
        }
    }

    public Parsed fallback(String message, String risk) {
        List<String> reasons = new ArrayList<>();
        if (message != null && !message.isBlank()) {
            reasons.add(message);
        }
        List<String> risks = new ArrayList<>();
        risks.add(risk == null || risk.isBlank() ? "模型未配置或输出异常，已降级为规则文本" : risk);
        return new Parsed("WATCH", BigDecimal.ZERO,
                message == null || message.isBlank() ? "模型暂不可用，已降级为规则文本" : message,
                reasons, risks, DEFAULT_DISCLAIMER, "", "", "");
    }

    public String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "[]";
        }
    }

    private static String extractJson(String raw) {
        String text = raw.trim();
        if (text.startsWith("```")) {
            int start = text.indexOf('\n');
            int end = text.lastIndexOf("```");
            if (start >= 0 && end > start) {
                text = text.substring(start + 1, end).trim();
            }
        }
        int first = text.indexOf('{');
        int last = text.lastIndexOf('}');
        if (first < 0 || last <= first) {
            return null;
        }
        return text.substring(first, last + 1);
    }

    private static BigDecimal parseConfidence(JsonNode node) {
        try {
            BigDecimal value = new BigDecimal(node.asText("0"));
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                return BigDecimal.ZERO;
            }
            if (value.compareTo(BigDecimal.ONE) > 0) {
                return BigDecimal.ONE;
            }
            return value;
        } catch (Exception exception) {
            return BigDecimal.ZERO;
        }
    }

    private static List<String> textList(JsonNode node) {
        List<String> result = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String text = item.asText("").trim();
                if (!text.isEmpty()) {
                    result.add(text);
                }
            }
        }
        return result;
    }

    public record Parsed(String action, BigDecimal confidence, String summary, List<String> reasons,
                         List<String> risks, String disclaimer, String longTermView, String midTermView,
                         String shortTermView) {
    }
}
