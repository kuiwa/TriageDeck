package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 OCR 文本块按题号与行距聚合成「题块」，并推断题型（ADR-0052 / ADR-0053）。
 *
 * <p>题型识别先按 y 顺序扫描分区标题（如「一、选择题」）并沿用到后续题块；
 * 题块内再用关键词与结构特征（A/B/C/D 选项、下划线/空括号、√×、计算/解方程等）补判。</p>
 */
final class QuestionBlockGrouper {

    record Block(double x, double y, double w, double h, String text, String questionType) {
        Block(double x, double y, double w, double h, String text) {
            this(x, y, w, h, text, inferQuestionType(text));
        }

        double right() {
            return x + w;
        }

        double bottom() {
            return y + h;
        }
    }

    /** 分组诊断计数：输入块数、非法丢弃、分区标题跳过、超上限截断（ADR-0054）。 */
    record GroupStats(int inputBlocks, int invalidDropped, int sectionHeaders, int truncated) {
    }

    record Grouped(List<Block> blocks, GroupStats stats) {
    }

    /** 题号开头；兼容题号前有手写答案字母，如 (A) 1. (ADR-0082 / 任务 159)。 */
    private static final Pattern QUESTION_START = Pattern.compile(
            "^\\s*(?:(?:[（(]\\s*[A-Fa-f]\\s*[)）]\\s*)|(?:[A-Fa-f]\\s*(?=\\d)))?"
                    + "(\\d+\\s*[.、．)）]|[（(]\\s*\\d+\\s*[)）]|[一二三四五六七八九十]+\\s*[、.．])");
    private static final Pattern SECTION_HEADER = Pattern.compile(
            "^\\s*([一二三四五六七八九十]+\\s*[、.．]|第[一二三四五六七八九十]+[部分大题节])\\s*(.*)$");
    private static final Pattern OPTION_MARK = Pattern.compile("(?:^|\\s)([A-D])\\s*[.．、:：)）]");
    /** 选项行：A. xxx / （A）xxx；题块内即使行距较大也应并入上一题（ADR-0062 #106）。 */
    private static final Pattern OPTION_START = Pattern.compile(
            "^\\s*(?:[A-F]\\s*[.．、:：)）]|[（(]\\s*[A-F]\\s*[)）])");
    /** 版面标题/页眉等非题目类型：除非本身是题号开头，否则不作为题目（ADR-0069 #123）。 */
    private static final java.util.Set<String> NON_QUESTION_TYPES = java.util.Set.of(
            "title", "header", "footer", "page_number", "aside_text", "caption", "footnote",
            "image", "image_caption");
    /** 单页最多保留题块数：40 过于保守会静默丢掉后面的正确题（ADR-0054 提升到 200 并记录截断）。 */
    private static final int MAX_BLOCKS = 200;

    private QuestionBlockGrouper() {
    }

    static List<Block> group(List<OcrMarkupParser.Block> blocks) {
        return groupWithStats(blocks).blocks();
    }

    static Grouped groupWithStats(List<OcrMarkupParser.Block> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return new Grouped(List.of(), new GroupStats(0, 0, 0, 0));
        }
        List<OcrMarkupParser.Block> sorted = OcrReadingOrder.sort(blocks).stream()
                .filter(block -> block.w() > 0 && block.h() > 0 && block.text() != null
                        && !block.text().isBlank())
                .toList();
        int invalidDropped = blocks.size() - sorted.size();
        if (sorted.isEmpty()) {
            return new Grouped(List.of(), new GroupStats(blocks.size(), invalidDropped, 0, 0));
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
        String currentSectionType = "";
        int sectionHeaders = 0;
        OcrMarkupParser.Block previousBlock = null;
        for (OcrMarkupParser.Block block : sorted) {
            String line = block.text().strip();
            String type = block.type() == null ? "" : block.type().toLowerCase(java.util.Locale.ROOT);
            boolean starts = QUESTION_START.matcher(line).find();
            if (isSectionHeaderLine(line)
                    || (NON_QUESTION_TYPES.contains(type) && !starts)) {
                if (open) {
                    result.add(new Block(x0, y0, x1 - x0, y1 - y0, text.toString().strip(),
                            resolveType(text.toString(), currentSectionType)));
                }
                open = false;
                if (isSectionHeaderLine(line)) {
                    sectionHeaders++;
                    String sectionType = detectSectionHeader(line);
                    if (!sectionType.isEmpty()) {
                        currentSectionType = sectionType;
                    }
                }
                continue;
            }
            String lowerType = type;
            boolean tableBlock = "table".equals(lowerType) || line.regionMatches(true, 0, "<table", 0, 6);
            boolean optionContinuation = open && (OPTION_START.matcher(line).find() || tableBlock);
            boolean columnBreak = enoughColumnJump(previousBlock, block);
            boolean gap = open && !optionContinuation
                    && (block.y() - lastBottom > gapLimit || columnBreak);
            if (!open || starts || gap) {
                if (open) {
                    result.add(new Block(x0, y0, x1 - x0, y1 - y0, text.toString().strip(), resolveType(text.toString(), currentSectionType)));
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
                    text.append('\n');
                }
                text.append(line);
            }
            lastBottom = Math.max(lastBottom, block.y() + block.h());
            previousBlock = block;
        }
        if (open) {
            result.add(new Block(x0, y0, x1 - x0, y1 - y0, text.toString().strip(), resolveType(text.toString(), currentSectionType)));
        }
        int truncated = Math.max(0, result.size() - MAX_BLOCKS);
        List<Block> limited = truncated > 0 ? new ArrayList<>(result.subList(0, MAX_BLOCKS)) : result;
        return new Grouped(limited, new GroupStats(blocks.size(), invalidDropped, sectionHeaders, truncated));
    }

    private static boolean enoughColumnJump(OcrMarkupParser.Block previous,
                                            OcrMarkupParser.Block current) {
        return OcrReadingOrder.isColumnBreak(previous, current);
    }

    static boolean isSectionHeaderLine(String line) {
        return line != null && SECTION_HEADER.matcher(line).find();
    }

    /** 识别分区标题文本（如「一、选择题」「二、填空题」）；不是分区标题返回空串。 */
    static String detectSectionHeader(String line) {
        if (line == null) {
            return "";
        }
        Matcher matcher = SECTION_HEADER.matcher(line);
        if (!matcher.find()) {
            return "";
        }
        String rest = matcher.group(2) == null ? "" : matcher.group(2);
        String type = inferByKeyword(rest);
        if (!QuestionTypes.UNKNOWN.equals(type) || type.equals(QuestionTypes.OTHER)) {
            return type;
        }
        if (rest.contains("判断") || rest.contains("对错") || rest.contains("√") || rest.contains("×")) {
            return QuestionTypes.OTHER;
        }
        return "";
    }

    private static String resolveType(String text, String sectionType) {
        String keyword = inferByKeyword(text);
        if (!QuestionTypes.UNKNOWN.equals(keyword)) {
            return keyword;
        }
        if (sectionType != null && !sectionType.isBlank() && !QuestionTypes.UNKNOWN.equals(sectionType)) {
            return sectionType;
        }
        return inferByStructure(text);
    }

    /** 仅按关键词推断题型（兼容旧调用）。 */
    static String inferQuestionType(String text) {
        String keyword = inferByKeyword(text);
        if (!QuestionTypes.UNKNOWN.equals(keyword)) {
            return keyword;
        }
        String structure = inferByStructure(text);
        return QuestionTypes.UNKNOWN.equals(structure) ? QuestionTypes.UNKNOWN : structure;
    }

    private static String inferByKeyword(String text) {
        if (text == null) {
            return QuestionTypes.UNKNOWN;
        }
        String value = text;
        if (value.contains("单项选择") || value.contains("选择题") || value.contains("选择")) {
            return "选择";
        }
        if (value.contains("判断") || value.contains("对错")) {
            return QuestionTypes.OTHER;
        }
        if (value.contains("填空")) {
            return "填空";
        }
        if (value.contains("计算") || value.contains("解方程") || value.contains("竖式")
                || value.contains("脱式") || value.contains("口算")) {
            return "计算";
        }
        if (value.contains("阅读理解") || value.contains("阅读")) {
            return "阅读";
        }
        if (value.contains("作文") || value.contains("写作") || value.contains("习作")) {
            return "写作";
        }
        if (value.contains("解决问题") || value.contains("应用题") || value.contains("解答")) {
            return "解答";
        }
        if (value.contains("听力") || value.contains("Listen")) {
            return "听力";
        }
        if (value.contains("实验")) {
            return "实验";
        }
        return QuestionTypes.UNKNOWN;
    }

    private static String inferByStructure(String text) {
        if (text == null || text.isBlank()) {
            return QuestionTypes.UNKNOWN;
        }
        int options = 0;
        Matcher matcher = OPTION_MARK.matcher(text);
        java.util.Set<String> letters = new java.util.HashSet<>();
        while (matcher.find()) {
            letters.add(matcher.group(1));
        }
        options = letters.size();
        if (options >= 2) {
            return "选择";
        }
        if (text.contains("____") || text.contains("（ ）") || text.contains("( )")
                || text.contains("（  ）") || text.contains("()")) {
            return "填空";
        }
        if (text.contains("√") || text.contains("×")) {
            return QuestionTypes.OTHER;
        }
        return QuestionTypes.UNKNOWN;
    }
}
