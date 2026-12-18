package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 把单页 OCR 块切成「页 → 部分/大题（标题/共享资料）→ 小题（题干/选项/表格/配图）」（ADR-0082 / 任务 159、ADR-0088 / 任务 167）。
 *
 * <p>分层规则：</p>
 * <ul>
 *   <li>「第X部分」只作为 part 分组；「一、二、…」大写中文数字为大题边界。</li>
 *   <li>大题内先识别答案行、听力提示、表格/图片/图表等资料，归入 shared；答案行不切题。</li>
 *   <li>题号规则排除答案行、对话行（A: 32 / B: 33）以及题号后续不是题目内容的情况；兼容 (○) 4. 这类手写符号。</li>
 *   <li>选项行（A./B./C./D.）优先按 y 对齐归并到当前小题，避免右侧列被排到整页末尾。</li>
 * </ul>
 */
final class ExamStructureBuilder {

    private static final Pattern QUESTION_START = Pattern.compile(
            "^\\s*(?:[（(]\\s*([A-Fa-f0Oo○\\(\\)（） ]{0,3})\\s*[)）]\\s*|[A-Fa-f]\\s*(?=\\d))?"
                    + "(?:(\\d+)\\s*[.、．)）]|[（(]\\s*(\\d+)\\s*[)）])"
                    + "(.*)$");
    private static final Pattern OPTION_START = Pattern.compile(
            "^\\s*(?:[A-F]\\s*[.．、:：)）]|[（(]\\s*[A-F]\\s*[)）])");
    private static final Pattern ANSWER_LINE = Pattern.compile(
            "^(?:\\s*\\d+\\s*[.．、]?\\s*[A-Fa-f]?\\s*){2,}$");
    /** 答案行：题号+单个选项字母（如 26. C 27. A 28. E）。 */
    private static final Pattern ANSWER_LETTER = Pattern.compile("\\d+\\s*[.．、]?\\s*[A-Fa-f](?:\\s|$)");
    private static final Pattern DIALOGUE_LINE = Pattern.compile("^\\s*[A-Za-z]\\s*[:：]\\s*\\d+");
    private static final Pattern LISTENING_PROMPT = Pattern.compile("^\\s*听.*回答第");
    private static final Pattern PART_HEADER = Pattern.compile("^\\s*第[一二三四五六七八九十]+(?:部分|大题|节).*");
    private static final Pattern SECTION_HEADER = Pattern.compile(
            "^\\s*([一二三四五六七八九十]+)\\s*[、.．]\\s*(.*)$");
    private static final java.util.Set<String> DECORATION_TYPES = java.util.Set.of(
            "header", "footer", "page_number", "aside_text");

    private ExamStructureBuilder() {
    }

    static ExamDocument build(UUID imageId, int ordinal, String fileName,
                              List<OcrMarkupParser.Block> blocks,
                              Map<String, UUID> assetIdsByBlockKey) {
        List<OcrMarkupParser.Block> ordered = OcrReadingOrder.sort(blocks);
        List<ExamDocument.ExamBlock> decorations = new ArrayList<>();
        List<ExamDocument.ExamBlock> intro = new ArrayList<>();
        List<MutableSection> sections = new ArrayList<>();
        MutableSection section = null;
        MutableQuestion question = null;
        String currentPart = "";
        double lastQuestionY = -1;
        long lastQuestionNumber = -1;

        for (OcrMarkupParser.Block block : ordered) {
            String type = block.type() == null ? "text" : block.type().toLowerCase(Locale.ROOT);
            String text = block.text() == null ? "" : block.text().strip();
            UUID assetId = assetIdsByBlockKey == null ? null
                    : assetIdsByBlockKey.get(blockKey(block));
            boolean hasContent = !text.isEmpty() || "image".equals(type);
            if (!hasContent) {
                continue;
            }
            if (DECORATION_TYPES.contains(type)) {
                decorations.add(toBlock("decoration", type, text, block, assetId));
                continue;
            }
            if ("title".equals(type) && PART_HEADER.matcher(text).matches()) {
                currentPart = text;
                section = new MutableSection(text, "part", currentPart, ordinal);
                sections.add(section);
                question = null;
                lastQuestionY = -1;
                lastQuestionNumber = -1;
                continue;
            }
            if ("image".equals(type)) {
                ExamDocument.ExamBlock image = toBlock("image", type, text, block, assetId);
                if (question != null) {
                    question.blocks.add(image);
                } else if (section != null) {
                    section.shared.add(image);
                } else {
                    intro.add(image);
                }
                continue;
            }
            if (text.isEmpty()) {
                continue;
            }
            boolean sectionHeader = QuestionBlockGrouper.isSectionHeaderLine(text)
                    || ("title".equals(type) && SECTION_HEADER.matcher(text).matches());
            if (sectionHeader) {
                section = new MutableSection(text, "section", currentPart, ordinal);
                sections.add(section);
                question = null;
                lastQuestionY = -1;
                lastQuestionNumber = -1;
                continue;
            }
            if (isAnswerLine(text) || LISTENING_PROMPT.matcher(text).find()) {
                if (section != null) {
                    section.shared.add(toBlock("shared", type, text, block, assetId));
                } else {
                    intro.add(toBlock("text", type, text, block, assetId));
                }
                continue;
            }
            boolean table = "table".equals(type) || text.regionMatches(true, 0, "<table", 0, 6);
            if (table) {
                ExamDocument.ExamBlock tableBlock = toBlock("table", type, text, block, assetId);
                if (question != null && block.y() <= question.maxBottom + 0.05) {
                    question.blocks.add(tableBlock);
                    question.maxBottom = Math.max(question.maxBottom, block.y() + block.h());
                } else if (section != null) {
                    section.shared.add(tableBlock);
                } else {
                    intro.add(tableBlock);
                }
                continue;
            }
            if ("image_caption".equals(type)) {
                ExamDocument.ExamBlock caption = toBlock("caption", type, text, block, assetId);
                if (question != null) {
                    question.blocks.add(caption);
                } else if (section != null) {
                    section.shared.add(caption);
                } else {
                    intro.add(caption);
                }
                continue;
            }
            boolean dialogue = DIALOGUE_LINE.matcher(text).find();
            Matcher questionMatcher = QUESTION_START.matcher(text);
            boolean option = OPTION_START.matcher(text).find();
            boolean bareNumber = text.matches("^\\s*\\d+\\s*[.、．)）]?\\s*$");
            boolean questionStart = questionMatcher.find()
                    && !isAnswerLine(text)
                    && !dialogue
                    && !(bareNumber && section != null && section.questions.isEmpty())
                    && !bareNumber;
            if (questionStart && section != null) {
                String number = questionMatcher.group(2) != null
                        ? questionMatcher.group(2) : questionMatcher.group(3);
                long numeric = parseNumber(number);
                boolean sameRowOption = option && question != null
                        && Math.abs(block.y() - lastQuestionY) <= Math.max(0.015, block.h() * 0.6);
                if (sameRowOption) {
                    question.blocks.add(toBlock("option", type, text, block, assetId));
                    continue;
                }
                if (numeric > 0 && lastQuestionNumber > 0 && numeric < lastQuestionNumber && !sameRowOption) {
                    // 跨栏/重排造成的倒序题号：尽量归入当前小题的选项或资料
                    if (option && question != null) {
                        question.blocks.add(toBlock("option", type, text, block, assetId));
                        continue;
                    }
                }
                if (section.questions.isEmpty() && section.kind.equals("part")) {
                    section = new MutableSection("", "section", currentPart, ordinal);
                    sections.add(section);
                }
                question = new MutableQuestion(number == null ? "" : number);
                section.questions.add(question);
                question.blocks.add(toBlock("text", type, text, block, assetId));
                question.maxBottom = block.y() + block.h();
                lastQuestionY = block.y();
                lastQuestionNumber = numeric;
                continue;
            }
            if (questionStart && section == null) {
                section = new MutableSection("", "section", currentPart, ordinal);
                sections.add(section);
                String number = questionMatcher.group(2) != null
                        ? questionMatcher.group(2) : questionMatcher.group(3);
                question = new MutableQuestion(number == null ? "" : number);
                section.questions.add(question);
                question.blocks.add(toBlock("text", type, text, block, assetId));
                question.maxBottom = block.y() + block.h();
                lastQuestionY = block.y();
                lastQuestionNumber = parseNumber(number);
                continue;
            }
            String kind = option ? "option" : "text";
            ExamDocument.ExamBlock item = toBlock(kind, type, text, block, assetId);
            if (question != null) {
                question.blocks.add(item);
                question.maxBottom = Math.max(question.maxBottom, block.y() + block.h());
                if (option) {
                    lastQuestionY = Math.max(lastQuestionY, block.y());
                }
            } else if (section != null) {
                section.shared.add(item);
            } else {
                intro.add(item);
            }
        }

        List<ExamDocument.ExamSection> builtSections = new ArrayList<>(sections.size());
        for (MutableSection s : sections) {
            List<ExamDocument.ExamQuestion> questions = new ArrayList<>(s.questions.size());
            for (MutableQuestion q : s.questions) {
                questions.add(new ExamDocument.ExamQuestion(null, q.number, List.copyOf(q.blocks),
                        ordinal, null, null));
            }
            builtSections.add(new ExamDocument.ExamSection(null, s.title, s.kind, s.partTitle,
                    s.page, s.page, List.copyOf(s.shared), questions));
        }
        ExamDocument.ExamPage page = new ExamDocument.ExamPage(imageId, ordinal,
                fileName == null ? "" : fileName, List.copyOf(decorations), List.copyOf(intro),
                builtSections);
        return ExamDocumentIds.assignIds(new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(page)));
    }

    static String blockKey(OcrMarkupParser.Block block) {
        return Math.round(block.x() * 10000) + "|" + Math.round(block.y() * 10000) + "|"
                + Math.round(block.w() * 10000) + "|" + Math.round(block.h() * 10000) + "|"
                + (block.type() == null ? "text" : block.type().toLowerCase(Locale.ROOT));
    }

    static boolean isAnswerLine(String line) {
        if (line == null) {
            return false;
        }
        String value = line.strip();
        if (value.length() < 4 || !ANSWER_LINE.matcher(value).matches()) {
            return false;
        }
        int digits = 0;
        for (int i = 0; i < value.length(); i++) {
            if (Character.isDigit(value.charAt(i))) {
                digits++;
            }
        }
        if (digits < 2) {
            return false;
        }
        Matcher m = ANSWER_LETTER.matcher(value);
        int pairs = 0;
        while (m.find()) {
            pairs++;
        }
        return pairs >= 2;
    }

    private static long parseNumber(String number) {
        if (number == null) {
            return -1;
        }
        try {
            return Long.parseLong(number.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static ExamDocument.ExamBlock toBlock(String kind, String type, String text,
                                                  OcrMarkupParser.Block block, UUID assetId) {
        return new ExamDocument.ExamBlock(kind, type, text, block.x(), block.y(), block.w(),
                block.h(), assetId);
    }

    private static final class MutableSection {
        private final String title;
        private final String kind;
        private final String partTitle;
        private final int page;
        private final List<ExamDocument.ExamBlock> shared = new ArrayList<>();
        private final List<MutableQuestion> questions = new ArrayList<>();

        private MutableSection(String title, String kind, String partTitle, int page) {
            this.title = title;
            this.kind = kind;
            this.partTitle = partTitle == null ? "" : partTitle;
            this.page = page;
        }
    }

    private static final class MutableQuestion {
        private final String number;
        private final List<ExamDocument.ExamBlock> blocks = new ArrayList<>();
        private double maxBottom;

        private MutableQuestion(String number) {
            this.number = number;
        }
    }
}
