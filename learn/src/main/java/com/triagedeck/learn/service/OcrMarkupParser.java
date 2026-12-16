package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 解析 DeepSeek OCR 返回文本里的坐标标记（ADR-0050 §0.2 / ADR-0055）。
 *
 * <p>{@code purpose=rich_layout_recognition} 的真实格式是：
 * {@code <｜ref｜>text<｜/ref｜><｜box｜>[[x1,y1,x2,y2]]<｜/box｜> 正文}，
 * ref 内是版面类型（text/title/list/image/table/page_number 等），正文在 {@code </box>} 之后。
 * 兼容旧格式（正文写在 ref 内）。坐标按页面宽高归一化到 0–1000，这里转换成 0..1 的框；
 * 宽或高为 0 的退化框（长输出截断后的重复占位）会被丢弃，连续完全相同的块只保留一个。</p>
 */
final class OcrMarkupParser {

    /** 带版面类型（text/title/list/...）的 OCR 文本块；保留 5 参构造兼容旧调用（type=text）。 */
    record Block(String text, double x, double y, double w, double h, String type) {
        Block(String text, double x, double y, double w, double h) {
            this(text, x, y, w, h, "text");
        }
    }

    record Parsed(String plainText, List<Block> blocks, int markerCount, int droppedCount) {
        Parsed(String plainText, List<Block> blocks) {
            this(plainText, blocks, blocks.size(), 0);
        }
    }

    // 容错：ref 与 box 之间允许多余空白，坐标括号允许单/双中括号（DeepSeek 偶发格式差异）
    private static final Pattern MARKER = Pattern.compile(
            "<\\|ref\\|>(.*?)<\\|/ref\\|>\\s*<\\|box\\|>\\s*\\[\\[?\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*,\\s*(-?\\d+)\\s*\\]\\]?\\s*<\\|/box\\|>",
            Pattern.DOTALL);
    // list 块可能承载选项（A. B. C. D.），有正文时保留；空块仍会在下方跳过（ADR-0062）
    private static final Set<String> SKIP_TYPES = Set.of("image", "page_number");
    private static final Set<String> KNOWN_TYPES = Set.of(
            "text", "title", "list", "table", "image", "header", "footer", "page_number",
            "aside_text", "caption", "equation", "footnote", "reference");
    private static final double SCALE = 1000.0;

    private OcrMarkupParser() {
    }

    static Parsed parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new Parsed("", List.of(), 0, 0);
        }
        String normalized = raw.replace('｜', '|');
        Matcher matcher = MARKER.matcher(normalized);
        List<Marker> markers = new ArrayList<>();
        while (matcher.find()) {
            markers.add(new Marker(matcher.start(), matcher.end(), matcher.group(1).strip(),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)),
                    Integer.parseInt(matcher.group(4)), Integer.parseInt(matcher.group(5))));
        }
        int markerCount = markers.isEmpty() ? markerCount(normalized) : markers.size();
        List<Block> blocks = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        String lastKey = "";
        for (int i = 0; i < markers.size(); i++) {
            Marker marker = markers.get(i);
            int nextStart = i + 1 < markers.size() ? markers.get(i + 1).start() : normalized.length();
            String type = marker.ref().toLowerCase(Locale.ROOT);
            if (SKIP_TYPES.contains(type)) {
                continue;
            }
            String after = normalized.substring(marker.end(), nextStart).strip();
            String text;
            if (!after.isEmpty()) {
                text = after;
            } else if (!marker.ref().isEmpty() && !KNOWN_TYPES.contains(type)) {
                // 旧格式：正文写在 ref 内而非 box 后
                text = marker.ref();
            } else {
                continue;
            }
            Block block = toBlock(text, marker, type);
            if (block.w() <= 0 || block.h() <= 0) {
                continue;
            }
            String key = block.text() + "|" + block.x() + "|" + block.y() + "|"
                    + block.w() + "|" + block.h();
            if (key.equals(lastKey)) {
                continue;
            }
            lastKey = key;
            plain.append(text).append('\n');
            blocks.add(block);
        }
        int droppedCount = Math.max(0, markerCount - blocks.size());
        if (blocks.isEmpty()) {
            String stripped = MARKER.matcher(normalized).replaceAll(" ")
                    .replaceAll("<\\|ref\\|>.*?<\\|/ref\\|>", " ")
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

    private static Block toBlock(String text, Marker marker, String type) {
        double x1 = clamp(marker.x1() / SCALE);
        double y1 = clamp(marker.y1() / SCALE);
        double x2 = clamp(marker.x2() / SCALE);
        double y2 = clamp(marker.y2() / SCALE);
        double left = Math.min(x1, x2);
        double top = Math.min(y1, y2);
        double right = Math.max(x1, x2);
        double bottom = Math.max(y1, y2);
        return new Block(text, left, top, Math.max(right - left, 0.0), Math.max(bottom - top, 0.0), type);
    }

    private static double clamp(double value) {
        return Math.min(Math.max(value, 0.0), 1.0);
    }

    private record Marker(int start, int end, String ref, int x1, int y1, int x2, int y2) {
    }
}
