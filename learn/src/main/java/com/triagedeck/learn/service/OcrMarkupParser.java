package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析 DeepSeek OCR 返回文本里的坐标标记（ADR-0050 §0.2）。
 *
 * <p>格式：{@code <｜ref｜>文本<｜/ref｜><｜box｜>[[x1,y1,x2,y2]]<｜/box｜>}，
 * 坐标按页面宽高归一化到 0–1000；这里转换成 0..1 的框。解析不到标记时把残留文本
 * 当纯文本返回（blocks 为空）。</p>
 */
final class OcrMarkupParser {

    record Block(String text, double x, double y, double w, double h) {
    }

    record Parsed(String plainText, List<Block> blocks, int markerCount, int droppedCount) {
        Parsed(String plainText, List<Block> blocks) {
            this(plainText, blocks, blocks.size(), 0);
        }
    }

    // 容错：ref 与 box 之间允许多余空白，坐标括号允许单/双中括号（DeepSeek 偶发格式差异）
    private static final Pattern BLOCK = Pattern.compile(
            "<\\|ref\\|>(.*?)<\\|/ref\\|>\\s*<\\|box\\|>\\s*\\[\\[?\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*\\]\\]?\\s*<\\|/box\\|>",
            Pattern.DOTALL);
    private static final double SCALE = 1000.0;

    private OcrMarkupParser() {
    }

    static Parsed parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Parsed("", List.of(), 0, 0);
        }
        String normalized = raw.replace('｜', '|');
        List<Block> blocks = new ArrayList<>();
        Matcher matcher = BLOCK.matcher(normalized);
        StringBuilder plain = new StringBuilder();
        while (matcher.find()) {
            String text = matcher.group(1).strip();
            if (!text.isEmpty()) {
                plain.append(text).append('\n');
                blocks.add(toBlock(text, matcher));
            }
        }
        int markerCount = markerCount(normalized);
        int droppedCount = Math.max(0, markerCount - blocks.size());
        if (blocks.isEmpty()) {
            String stripped = BLOCK.matcher(normalized).replaceAll(" ")
                    .replace("<|ref|>", " ").replace("<|/ref|>", " ")
                    .replace("<|box|>", " ").replace("<|/box|>", " ")
                    .strip();
            return new Parsed(stripped, List.of(), markerCount, droppedCount);
        }
        return new Parsed(plain.toString().strip(), blocks, markerCount, droppedCount);
    }

    private static int markerCount(String normalized) {
        int boxes = count(normalized, "<|box|>");
        return boxes > 0 ? boxes : count(normalized, "<|ref|>");
    }

    private static int count(String value, String needle) {
        int count = 0;
        int index = 0;
        while ((index = value.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static Block toBlock(String text, Matcher matcher) {
        double x1 = clamp(Integer.parseInt(matcher.group(2)) / SCALE);
        double y1 = clamp(Integer.parseInt(matcher.group(3)) / SCALE);
        double x2 = clamp(Integer.parseInt(matcher.group(4)) / SCALE);
        double y2 = clamp(Integer.parseInt(matcher.group(5)) / SCALE);
        double left = Math.min(x1, x2);
        double top = Math.min(y1, y2);
        double right = Math.max(x1, x2);
        double bottom = Math.max(y1, y2);
        return new Block(text, left, top, Math.max(right - left, 0.0), Math.max(bottom - top, 0.0));
    }

    private static double clamp(double value) {
        return Math.min(Math.max(value, 0.0), 1.0);
    }
}
