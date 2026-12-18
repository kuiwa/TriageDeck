package com.triagedeck.learn.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 为结构化试卷的题目与块分配稳定 ID，并兼容升级前缺少 ID 的文档（ADR-0085 / ADR-0088）。
 * 旧文档按页内位置推导同一套确定性 UUID，前端即可直接持久化移除/保留状态。
 */
final class ExamDocumentIds {

    private static final UUID ZERO = new UUID(0L, 0L);

    private ExamDocumentIds() {
    }

    static ExamDocument assignIds(ExamDocument document) {
        if (document == null) {
            return new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(), List.of(), List.of(),
                List.of());
        }
        List<ExamDocument.ExamPage> pages = new ArrayList<>();
        if (document.pages() != null) {
            for (ExamDocument.ExamPage page : document.pages()) {
                pages.add(assignPageIds(page));
            }
        }
        List<UUID> removed = document.removedIds() == null
                ? List.of() : List.copyOf(document.removedIds());
        List<ExamDocument.QuestionStatusOverride> overrides = document.statusOverrides() == null
                ? List.of() : List.copyOf(document.statusOverrides());
        List<UUID> restored = document.handwritingRestoredIds() == null
                ? List.of() : List.copyOf(document.handwritingRestoredIds());
        return new ExamDocument(document.version(), pages, removed, overrides, restored);
    }

    static ExamDocument.ExamPage assignPageIds(ExamDocument.ExamPage page) {
        UUID imageId = page.imageId() == null ? ZERO : page.imageId();
        List<ExamDocument.ExamBlock> decorations = assignBlocks(page.decorations(), imageId, "decor");
        List<ExamDocument.ExamBlock> intro = assignBlocks(page.intro(), imageId, "intro");
        List<ExamDocument.ExamSection> sections = new ArrayList<>();
        List<ExamDocument.ExamSection> sourceSections =
                page.sections() == null ? List.of() : page.sections();
        for (int s = 0; s < sourceSections.size(); s++) {
            ExamDocument.ExamSection section = sourceSections.get(s);
            List<ExamDocument.ExamBlock> shared =
                    assignBlocks(section.shared(), imageId, "s" + s + ":shared");
            List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
            List<ExamDocument.ExamQuestion> sourceQuestions =
                    section.questions() == null ? List.of() : section.questions();
            for (int q = 0; q < sourceQuestions.size(); q++) {
                ExamDocument.ExamQuestion question = sourceQuestions.get(q);
                UUID questionId = question.id() != null
                        ? question.id() : questionId(imageId, s, q);
                List<ExamDocument.ExamBlock> blocks =
                        assignBlocks(question.blocks(), imageId, "s" + s + ":q" + q);
                questions.add(new ExamDocument.ExamQuestion(questionId, question.number(), blocks,
                        question.pageOrdinal(), question.status(), question.statusSource()));
            }
            UUID sectionId = section.id() != null
                    ? section.id() : sectionId(imageId, s);
            sections.add(new ExamDocument.ExamSection(sectionId, section.title(),
                    section.kind() == null || section.kind().isBlank() ? "section" : section.kind(),
                    section.partTitle() == null ? "" : section.partTitle(),
                    section.pageStart(), section.pageEnd(), shared, questions));
        }
        return new ExamDocument.ExamPage(imageId, page.ordinal(), page.fileName(),
                decorations, intro, sections);
    }

    private static List<ExamDocument.ExamBlock> assignBlocks(List<ExamDocument.ExamBlock> blocks,
                                                             UUID imageId, String scope) {
        if (blocks == null) {
            return List.of();
        }
        List<ExamDocument.ExamBlock> result = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            ExamDocument.ExamBlock block = blocks.get(i);
            UUID id = block.id() != null ? block.id() : blockId(imageId, scope, i);
            result.add(new ExamDocument.ExamBlock(id, block.kind(), block.type(), block.text(),
                    block.x(), block.y(), block.w(), block.h(), block.assetId(),
                    block.originalText(), block.inline(), block.cleanText()));
        }
        return result;
    }

    static UUID sectionId(UUID imageId, int sectionIndex) {
        return stableId("exam-section:" + imageId + ":" + sectionIndex);
    }

    static UUID questionId(UUID imageId, int sectionIndex, int questionIndex) {
        return stableId("exam-question:" + imageId + ":" + sectionIndex + ":" + questionIndex);
    }

    static UUID blockId(UUID imageId, String scope, int index) {
        return stableId("exam-block:" + imageId + ":" + scope + ":" + index);
    }

    private static UUID stableId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
