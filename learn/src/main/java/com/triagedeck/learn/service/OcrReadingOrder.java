package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 按坐标把 OCR 块排成合理的阅读顺序（ADR-0082 / 任务 159）。
 *
 * <p>先检测明显的双栏版式（左右两侧都有块、中间有竖向空白且无块跨越），
 * 有分栏时先左栏后右栏；否则按行聚类：垂直重叠/中心接近的块归为同一行，
 * 行内从左到右、行间从上到下。</p>
 */
final class OcrReadingOrder {

    private OcrReadingOrder() {
    }

    static List<OcrMarkupParser.Block> sort(List<OcrMarkupParser.Block> blocks) {
        List<OcrMarkupParser.Block> ordered = new ArrayList<>();
        for (List<OcrMarkupParser.Block> line : orderedLines(blocks)) {
            ordered.addAll(line);
        }
        return ordered;
    }

    /** 拼成阅读顺序文本：同一行用空格连接，不同行换行。 */
    static String joinText(List<OcrMarkupParser.Block> blocks) {
        List<List<OcrMarkupParser.Block>> allLines = orderedLines(blocks);
        StringBuilder sb = new StringBuilder();
        for (List<OcrMarkupParser.Block> line : allLines) {
            StringBuilder lineText = new StringBuilder();
            for (OcrMarkupParser.Block block : line) {
                String value = block.text() == null ? "" : block.text().strip();
                if (value.isEmpty()) {
                    continue;
                }
                if (!lineText.isEmpty()) {
                    lineText.append(' ');
                }
                lineText.append(value);
            }
            if (lineText.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(lineText);
        }
        return sb.toString();
    }

    /** 阅读顺序是否从左栏跳到右栏（用于分组时避免跨栏误合并）。 */
    static boolean isColumnBreak(OcrMarkupParser.Block previous, OcrMarkupParser.Block current) {
        if (previous == null || current == null) {
            return false;
        }
        double prevCenter = previous.x() + previous.w() / 2.0;
        double curCenter = current.x() + current.w() / 2.0;
        return curCenter > prevCenter + 0.15 && current.y() < previous.y() + previous.h();
    }

    private static List<List<OcrMarkupParser.Block>> orderedLines(List<OcrMarkupParser.Block> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return List.of();
        }
        List<OcrMarkupParser.Block> valid = blocks.stream()
                .filter(block -> block != null && block.w() > 0 && block.h() > 0)
                .filter(OcrReadingOrder::hasReadableContent)
                .toList();
        if (valid.isEmpty()) {
            return List.of();
        }
        if (valid.size() == 1) {
            return List.of(new ArrayList<>(valid));
        }
        double split = detectColumnSplit(valid);
        if (split > 0) {
            List<OcrMarkupParser.Block> left = new ArrayList<>();
            List<OcrMarkupParser.Block> right = new ArrayList<>();
            for (OcrMarkupParser.Block block : valid) {
                if (block.x() + block.w() / 2.0 < split) {
                    left.add(block);
                } else {
                    right.add(block);
                }
            }
            List<List<OcrMarkupParser.Block>> result = new ArrayList<>(lineGroups(left));
            result.addAll(lineGroups(right));
            return result;
        }
        return lineGroups(valid);
    }

    /** 空正文容器块（list/title 等）不参与行聚类，避免跨多行的大容器把整页合并成一行。 */
    private static boolean hasReadableContent(OcrMarkupParser.Block block) {
        if (block.text() != null && !block.text().isBlank()) {
            return true;
        }
        String type = block.type() == null ? "" : block.type().toLowerCase(java.util.Locale.ROOT);
        return "image".equals(type) || "table".equals(type);
    }

    private static List<List<OcrMarkupParser.Block>> lineGroups(List<OcrMarkupParser.Block> blocks) {
        List<OcrMarkupParser.Block> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingDouble(OcrMarkupParser.Block::y)
                .thenComparingDouble(OcrMarkupParser.Block::x));
        List<List<OcrMarkupParser.Block>> groups = new ArrayList<>();
        List<OcrMarkupParser.Block> current = null;
        double currentCenter = 0;
        double currentHeight = 0;
        for (OcrMarkupParser.Block block : sorted) {
            double center = block.y() + block.h() / 2.0;
            if (current != null) {
                double tolerance = Math.max(0.008, Math.max(currentHeight, block.h()) * 0.55);
                if (Math.abs(center - currentCenter) <= tolerance
                        && verticalOverlapRatio(current, block) >= 0.35) {
                    current.add(block);
                    currentCenter = (currentCenter * (current.size() - 1) + center) / current.size();
                    currentHeight = Math.max(currentHeight, block.h());
                    continue;
                }
            }
            current = new ArrayList<>();
            current.add(block);
            groups.add(current);
            currentCenter = center;
            currentHeight = block.h();
        }
        for (List<OcrMarkupParser.Block> group : groups) {
            group.sort(Comparator.comparingDouble(OcrMarkupParser.Block::x));
        }
        groups.sort(Comparator.comparingDouble(group -> group.stream()
                .mapToDouble(OcrMarkupParser.Block::y).average().orElse(0)));
        return groups;
    }

    private static double verticalOverlapRatio(List<OcrMarkupParser.Block> group,
                                               OcrMarkupParser.Block block) {
        double top = group.stream().mapToDouble(OcrMarkupParser.Block::y).min().orElse(block.y());
        double bottom = group.stream()
                .mapToDouble(item -> item.y() + item.h()).max().orElse(block.y() + block.h());
        double overlap = Math.max(0, Math.min(bottom, block.y() + block.h()) - Math.max(top, block.y()));
        double smaller = Math.min(bottom - top, block.h());
        return smaller <= 0 ? 0 : overlap / smaller;
    }

    /** 检测双栏分隔线：返回 split x（0..1），没有明显分栏返回 0。 */
    private static double detectColumnSplit(List<OcrMarkupParser.Block> blocks) {
        List<OcrMarkupParser.Block> textBlocks = blocks.stream()
                .filter(block -> block.text() != null && !block.text().isBlank())
                .toList();
        if (textBlocks.size() < 4) {
            return 0;
        }
        double best = 0;
        double bestBalance = Double.MAX_VALUE;
        for (int i = 30; i <= 70; i++) {
            double x = i / 100.0;
            int left = 0;
            int right = 0;
            boolean crossing = false;
            for (OcrMarkupParser.Block block : textBlocks) {
                double center = block.x() + block.w() / 2.0;
                if (block.x() < x - 0.02 && block.x() + block.w() > x + 0.02) {
                    crossing = true;
                    break;
                }
                if (center < x) {
                    left++;
                } else {
                    right++;
                }
            }
            if (crossing || left < 2 || right < 2) {
                continue;
            }
            double balance = Math.abs(left - right);
            if (balance < bestBalance) {
                bestBalance = balance;
                best = x;
            }
        }
        if (best <= 0) {
            return 0;
        }
        // 要求中线附近有实际空白带，避免把居中的宽标题误判为双栏
        final double split = best;
        double leftMaxRight = textBlocks.stream()
                .filter(block -> block.x() + block.w() / 2.0 < split)
                .mapToDouble(block -> block.x() + block.w())
                .max().orElse(0);
        double rightMinLeft = textBlocks.stream()
                .filter(block -> block.x() + block.w() / 2.0 >= split)
                .mapToDouble(OcrMarkupParser.Block::x)
                .min().orElse(1);
        return rightMinLeft - leftMaxRight >= 0.02 ? split : 0;
    }
}
