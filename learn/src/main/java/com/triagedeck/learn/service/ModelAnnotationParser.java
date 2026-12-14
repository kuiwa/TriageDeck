package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 视觉模型错题标注的解析与质量门槛（ADR-0049 §3）。
 *
 * <p>模型输出不可信：坐标越界、框太小、同一题多个框、置信度缺失都要在入库前处理。
 * 单条非法只丢该条，不让整批失败。</p>
 */
final class ModelAnnotationParser {

    static final double MIN_CONFIDENCE = 0.55;
    static final double DEFAULT_CONFIDENCE = 0.6;
    static final double MIN_BOX_SIDE = 0.01;
    static final double MAX_OVERLAP = 0.6;
    static final double MAX_CONTAINMENT = 0.8;
    static final int MAX_ITEMS = 30;

    record Item(double x, double y, double w, double h, String label, String errorType,
                String questionType, String stem, double confidence) {
    }

    private final ObjectMapper objectMapper;

    ModelAnnotationParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    List<Item> parse(String reply) throws Exception {
        JsonNode root = objectMapper.readTree(ModelJsonReply.stripCodeFence(reply));
        JsonNode items = root.path("items");
        if (!items.isArray()) {
            return List.of();
        }
        List<Item> parsed = new ArrayList<>();
        for (JsonNode node : items) {
            Item item = toItem(node);
            if (item != null) {
                parsed.add(item);
            }
        }
        return normalize(parsed);
    }

    /** 去重、按卷面排序并截断到单页上限（合并器也复用这套规则）。 */
    static List<Item> normalize(List<Item> parsed) {
        List<Item> deduped = dedupe(parsed);
        return deduped.size() <= MAX_ITEMS ? deduped : List.copyOf(deduped.subList(0, MAX_ITEMS));
    }

    private static Item toItem(JsonNode node) {
        double x = node.path("x").asDouble(-1);
        double y = node.path("y").asDouble(-1);
        double w = node.path("w").asDouble(-1);
        double h = node.path("h").asDouble(-1);
        if (!validBox(x, y, w, h)) {
            return null;
        }
        String label = node.path("label").asText("").strip();
        if (label.isEmpty()) {
            return null;
        }
        double confidence = confidenceOf(node);
        if (confidence < MIN_CONFIDENCE) {
            return null;
        }
        return new Item(x, y, w, h, label,
                AnnotationErrorTypes.normalize(node.path("errorType").asText("")),
                QuestionTypes.normalize(node.path("questionType").asText("")),
                node.path("stem").asText("").strip(), confidence);
    }

    private static boolean validBox(double x, double y, double w, double h) {
        return !Double.isNaN(x) && !Double.isNaN(y) && !Double.isNaN(w) && !Double.isNaN(h)
                && x >= 0 && y >= 0 && w >= MIN_BOX_SIDE && h >= MIN_BOX_SIDE
                && x + w <= 1.00001 && y + h <= 1.00001;
    }

    /** 模型可能不给、给 0 或给越界值；缺失/非正数按中性 0.6 处理，避免整批误丢。 */
    private static double confidenceOf(JsonNode node) {
        JsonNode value = node.path("confidence");
        if (!value.isNumber()) {
            return DEFAULT_CONFIDENCE;
        }
        double confidence = value.asDouble();
        if (Double.isNaN(confidence) || confidence <= 0 || confidence > 1) {
            return DEFAULT_CONFIDENCE;
        }
        return confidence;
    }

    private static List<Item> dedupe(List<Item> items) {
        List<Item> byConfidence = new ArrayList<>(items);
        byConfidence.sort(Comparator.comparingDouble(Item::confidence).reversed());
        List<Item> kept = new ArrayList<>();
        for (Item candidate : byConfidence) {
            boolean duplicate = kept.stream().anyMatch(existing -> sameQuestion(existing, candidate));
            if (!duplicate) {
                kept.add(candidate);
            }
        }
        kept.sort(Comparator.comparingDouble(Item::y).thenComparingDouble(Item::x));
        return kept;
    }

    private static boolean sameQuestion(Item a, Item b) {
        double intersection = intersectionArea(a, b);
        if (intersection <= 0) {
            return false;
        }
        double smaller = Math.min(a.w() * a.h(), b.w() * b.h());
        if (smaller > 0 && intersection / smaller >= MAX_CONTAINMENT) {
            return true;
        }
        double union = a.w() * a.h() + b.w() * b.h() - intersection;
        return union > 0 && intersection / union >= MAX_OVERLAP;
    }

    private static double intersectionArea(Item a, Item b) {
        double left = Math.max(a.x(), b.x());
        double top = Math.max(a.y(), b.y());
        double right = Math.min(a.x() + a.w(), b.x() + b.w());
        double bottom = Math.min(a.y() + a.h(), b.y() + b.h());
        return Math.max(0, right - left) * Math.max(0, bottom - top);
    }
}
