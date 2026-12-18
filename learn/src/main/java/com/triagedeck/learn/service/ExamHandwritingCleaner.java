package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 去手写规则清洗（ADR-0095 / 阶段 4）：为每个块派生 {@code cleanText}，不修改 OCR 原文 {@code text}。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>去掉题号前手写答案前缀（{@code (B) 11.} / {@code (A)12.} / {@code B11.} / {@code (0) 4.}）；</li>
 *   <li>清空括号/横线内的单字母答案（保留括号/横线空白）；</li>
 *   <li>清空独立答案行（{@code 6. 7. B 8. A}）与题号+答案块（{@code 26. C}）。</li>
 * </ul>
 *
 * <p>保护：已人工编辑块（originalText 非空）、被恢复原文的块、图片、表格、装饰块、
 * 印刷选项字母、分数说明（共N小题…）、非单字母括号（最可能的）均不改写。</p>
 */
final class ExamHandwritingCleaner {

    /** 题号前手写答案前缀：(B) 11. / （A）12. / (0) 4. / B11. / B 11. */
    private static final Pattern ANSWER_PREFIX = Pattern.compile(
            "^\\s*(?:[（(]\\s*[A-Fa-f0Oo○]{1,2}\\s*[)）]\\s*(?=\\d)"
                    + "|[A-Fa-f]\\s*(?=\\d+\\s*[.．、)）]))");
    /** 括号内单字母答案：(A) / （ B ） → 空白括号。 */
    private static final Pattern ANSWER_PAREN = Pattern.compile("[（(]\\s*[A-Fa-f]\\s*[)）]");
    /** 横线内单字母答案：__B__ / __B（后接空白或标点）。 */
    private static final Pattern UNDERLINE_WRAPPED = Pattern.compile("(_{2,})\\s*[A-Fa-f]\\s*(?=_{2,})");
    private static final Pattern UNDERLINE_TRAILING = Pattern.compile(
            "(_{2,})\\s*[A-Fa-f](?=$|[\\s,，.。;；:：!?！？)）])");
    /** 单条「题号. 答案」：26. C → 26. ____。 */
    private static final Pattern ANSWER_TOKEN_LINE = Pattern.compile(
            "^\\s*(\\d{1,3})\\s*[.．、]\\s*[A-Fa-f]\\s*$");
    /** 独立答案行中的单字母答案。 */
    private static final Pattern ANSWER_LINE_LETTER = Pattern.compile(
            "(?<![\\dA-Za-z])[A-Fa-f](?![\\dA-Za-z])");

    private ExamHandwritingCleaner() {
    }

    static List<ExamDocument.ExamPage> apply(List<ExamDocument.ExamPage> pages, Set<UUID> restoredIds) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        Set<UUID> restored = restoredIds == null ? Set.of() : restoredIds;
        List<ExamDocument.ExamPage> result = new ArrayList<>(pages.size());
        for (ExamDocument.ExamPage page : pages) {
            List<ExamDocument.ExamSection> sections = new ArrayList<>();
            for (ExamDocument.ExamSection section : page.sections() == null
                    ? List.<ExamDocument.ExamSection>of() : page.sections()) {
                List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
                for (ExamDocument.ExamQuestion question : section.questions() == null
                        ? List.<ExamDocument.ExamQuestion>of() : section.questions()) {
                    questions.add(new ExamDocument.ExamQuestion(question.id(), question.number(),
                            cleanBlocks(question.blocks(), restored), question.pageOrdinal(),
                            question.status(), question.statusSource()));
                }
                sections.add(new ExamDocument.ExamSection(section.id(), section.title(),
                        section.kind(), section.partTitle(), section.pageStart(), section.pageEnd(),
                        cleanBlocks(section.shared(), restored), questions));
            }
            result.add(new ExamDocument.ExamPage(page.imageId(), page.ordinal(), page.fileName(),
                    cleanBlocks(page.decorations(), restored), cleanBlocks(page.intro(), restored),
                    sections));
        }
        return result;
    }

    static String cleanText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                builder.append('\n');
            }
            builder.append(cleanLine(lines[i]));
        }
        return builder.toString();
    }

    private static String cleanLine(String line) {
        if (line.isBlank()) {
            return line;
        }
        String value = line;
        Matcher prefix = ANSWER_PREFIX.matcher(value);
        if (prefix.find()) {
            value = value.substring(0, prefix.start()) + value.substring(prefix.end());
        }
        if (ExamStructureBuilder.isAnswerLine(value)) {
            return ANSWER_LINE_LETTER.matcher(value).replaceAll("___");
        }
        Matcher token = ANSWER_TOKEN_LINE.matcher(value);
        if (token.matches()) {
            return token.group(1) + ". ____";
        }
        value = ANSWER_PAREN.matcher(value).replaceAll(match -> {
            String found = match.group();
            return found.startsWith("（") ? "（ ）" : "( )";
        });
        value = UNDERLINE_WRAPPED.matcher(value).replaceAll("$1");
        value = UNDERLINE_TRAILING.matcher(value).replaceAll("$1");
        return value;
    }

    private static List<ExamDocument.ExamBlock> cleanBlocks(List<ExamDocument.ExamBlock> blocks,
                                                            Set<UUID> restored) {
        if (blocks == null || blocks.isEmpty()) {
            return blocks == null ? List.of() : blocks;
        }
        List<ExamDocument.ExamBlock> result = new ArrayList<>(blocks.size());
        for (ExamDocument.ExamBlock block : blocks) {
            String clean = derivedCleanText(block, restored);
            result.add(clean == null ? block.withCleanText(null) : block.withCleanText(clean));
        }
        return List.copyOf(result);
    }

    private static String derivedCleanText(ExamDocument.ExamBlock block, Set<UUID> restored) {
        if (block == null || block.text() == null || block.text().isBlank()) {
            return null;
        }
        if ("image".equals(block.kind()) || "decoration".equals(block.kind())
                || "image".equalsIgnoreCase(block.type()) || "table".equalsIgnoreCase(block.type())
                || "header".equalsIgnoreCase(block.type()) || "footer".equalsIgnoreCase(block.type())
                || "page_number".equalsIgnoreCase(block.type())) {
            return null;
        }
        String text = block.text();
        if (text.regionMatches(true, 0, "<table", 0, 6)) {
            return null;
        }
        if (block.originalText() != null) {
            return null;
        }
        if (block.id() != null && restored.contains(block.id())) {
            return null;
        }
        String cleaned = cleanText(text);
        return cleaned == null || cleaned.equals(text) ? null : cleaned;
    }
}
