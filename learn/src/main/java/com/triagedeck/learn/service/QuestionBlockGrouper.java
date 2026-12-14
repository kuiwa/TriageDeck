package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 把 OCR 文本块按题号与行距聚合成「题块」（ADR-0052 #68）：
 * 用于无模型模式下给每道题一个候选框，并作为逐块模型判定的输入。
 */
final class QuestionBlockGrouper {

    record Block(double x, double y, double w, double h, String text) {
        double right() {
            return x + w;
        }

        double bottom() {
            return y + h;
        }
    }

    private static final Pattern QUESTION_START = Pattern.compile(
            "^\\s*(\\d+\\s*[.、．)）]|[（(]\\s*\\d+\\s*[)）]|[一二三四五六七八九十]+\\s*[、.．])");
    private static final int MAX_BLOCKS = 40;

    private QuestionBlockGrouper() {
    }

    static List<Block> group(List<OcrMarkupParser.Block> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<OcrMarkupParser.Block> sorted = blocks.stream()
                .filter(block -> block.w() > 0 && block.h() > 0 && block.text() != null
                        && !block.text().isBlank())
                .sorted(Comparator.comparingDouble(OcrMarkupParser.Block::y)
                        .thenComparingDouble(OcrMarkupParser.Block::x))
                .toList();
        if (sorted.isEmpty()) {
            return List.of();
        }
        double medianHeight = sorted.stream().mapToDouble(OcrMarkupParser.Block::h).sorted()
                .toArray()[sorted.size() / 2];
        double gapLimit = Math.max(0.025, medianHeight * 1.6);
        List<Block> result = new ArrayList<>();
        double x0 = 0;
        double y0 = 0;
        double x1 = 0;
        double y1 = 0;
        StringBuilder text = new StringBuilder();
        double lastBottom = 0;
        boolean open = false;
        for (OcrMarkupParser.Block block : sorted) {
            String line = block.text().strip();
            boolean starts = QUESTION_START.matcher(line).find();
            boolean gap = open && block.y() - lastBottom > gapLimit;
            if (!open || starts || gap) {
                if (open) {
                    result.add(new Block(x0, y0, x1 - x0, y1 - y0, text.toString().strip()));
                    if (result.size() >= MAX_BLOCKS) {
                        return result;
                    }
                }
                open = true;
                x0 = block.x();
                y0 = block.y();
                x1 = block.x() + block.w();
                y1 = block.y() + block.h();
                text = new StringBuilder(line);
            } else {
                x0 = Math.min(x0, block.x());
                y0 = Math.min(y0, block.y());
                x1 = Math.max(x1, block.x() + block.w());
                y1 = Math.max(y1, block.y() + block.h());
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(line);
            }
            lastBottom = Math.max(lastBottom, block.y() + block.h());
        }
        if (open) {
            result.add(new Block(x0, y0, x1 - x0, y1 - y0, text.toString().strip()));
        }
        return result.size() <= MAX_BLOCKS ? result : result.subList(0, MAX_BLOCKS);
    }

    static String inferQuestionType(String text) {
        if (text == null) {
            return QuestionTypes.UNKNOWN;
        }
        String value = text;
        if (value.contains("选择") || value.contains("单项选择") || value.contains("A.")) {
            return "选择";
        }
        if (value.contains("填空")) {
            return "填空";
        }
        if (value.contains("计算") || value.contains("解方程")) {
            return "计算";
        }
        if (value.contains("阅读") || value.contains("阅读理解")) {
            return "阅读";
        }
        if (value.contains("作文") || value.contains("写作")) {
            return "写作";
        }
        if (value.contains("解答") || value.contains("应用题")) {
            return "解答";
        }
        return QuestionTypes.UNKNOWN;
    }
}
