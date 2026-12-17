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
 * 把单页 OCR 块切成「页 → 大题（标题/共享材料）→ 小题（题干/选项/表格/配图）」（ADR-0082 / 任务 159）。
 * 无法归类的块兜底进入大题共享区或页 intro，保证 OCR 内容不丢。
 */
final class ExamStructureBuilder {

    private static final Pattern QUESTION_START = Pattern.compile(
            "^\\s*(?:[（(]\\s*[A-Fa-f]\\s*[)）]\\s*)?"
                    + "(?:(\\d+)\\s*[.、．)）]|[（(]\\s*(\\d+)\\s*[)）])");
    private static final Pattern OPTION_START = Pattern.compile(
            "^\\s*(?:[A-F]\\s*[.．、:：)）]|[（(]\\s*[A-F]\\s*[)）])");
    private static final Pattern ANSWER_LINE = Pattern.compile(
            "^(?:\\s*\\d+\\s*[.．、]?\\s*[A-Fa-f]?\\s*){2,}$");
    private static final Pattern LISTENING_PROMPT = Pattern.compile("^\\s*听.*回答第");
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
                    || ("title".equals(type) && text.matches("^第[一二三四五六七八九十]+[部分大题节].*"));
            if (sectionHeader) {
                section = new MutableSection(text);
                sections.add(section);
                question = null;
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
                if (question != null) {
                    question.blocks.add(tableBlock);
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
            Matcher questionMatcher = QUESTION_START.matcher(text);
            boolean option = OPTION_START.matcher(text).find();
            boolean questionStart = questionMatcher.find();
            if (questionStart) {
                String number = questionMatcher.group(1) != null
                        ? questionMatcher.group(1) : questionMatcher.group(2);
                if (section == null) {
                    section = new MutableSection("");
                    sections.add(section);
                }
                question = new MutableQuestion(number == null ? "" : number);
                section.questions.add(question);
                question.blocks.add(toBlock("text", type, text, block, assetId));
                continue;
            }
            String kind = option ? "option" : "text";
            ExamDocument.ExamBlock item = toBlock(kind, type, text, block, assetId);
            if (question != null) {
                question.blocks.add(item);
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
                questions.add(new ExamDocument.ExamQuestion(q.number, List.copyOf(q.blocks)));
            }
            builtSections.add(new ExamDocument.ExamSection(s.title, List.copyOf(s.shared), questions));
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
        return digits >= 2;
    }

    private static ExamDocument.ExamBlock toBlock(String kind, String type, String text,
                                                  OcrMarkupParser.Block block, UUID assetId) {
        return new ExamDocument.ExamBlock(kind, type, text, block.x(), block.y(), block.w(),
                block.h(), assetId);
    }

    private static final class MutableSection {
        private final String title;
        private final List<ExamDocument.ExamBlock> shared = new ArrayList<>();
        private final List<MutableQuestion> questions = new ArrayList<>();

        private MutableSection(String title) {
            this.title = title;
        }
    }

    private static final class MutableQuestion {
        private final String number;
        private final List<ExamDocument.ExamBlock> blocks = new ArrayList<>();

        private MutableQuestion(String number) {
            this.number = number;
        }
    }
}
