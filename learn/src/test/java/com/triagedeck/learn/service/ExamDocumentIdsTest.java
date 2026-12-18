package com.triagedeck.learn.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamDocumentIdsTest {

    @Test
    void should_assign_deterministic_ids_to_questions_and_blocks() {
        UUID imageId = UUID.randomUUID();
        OcrMarkupParser.Block block = new OcrMarkupParser.Block("1. 题目", 0.1, 0.2, 0.8, 0.05, "text");
        ExamDocument first = ExamStructureBuilder.build(imageId, 1, "p.jpg", List.of(block), java.util.Map.of());
        ExamDocument second = ExamStructureBuilder.build(imageId, 1, "p.jpg", List.of(block), java.util.Map.of());

        ExamDocument.ExamQuestion q1 = first.pages().get(0).sections().get(0).questions().get(0);
        ExamDocument.ExamQuestion q2 = second.pages().get(0).sections().get(0).questions().get(0);
        assertThat(q1.id()).isNotNull().isEqualTo(q2.id());
        assertThat(q1.blocks().get(0).id()).isNotNull().isEqualTo(q2.blocks().get(0).id());
    }

    @Test
    void should_preserve_block_edit_fields_when_assigning_ids() {
        UUID imageId = UUID.randomUUID();
        ExamDocument document = new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(
                new ExamDocument.ExamPage(imageId, 1, "p.jpg", List.of(), List.of(),
                        List.of(new ExamDocument.ExamSection("", List.of(
                                new ExamDocument.ExamBlock(null, "image", "image", "", 0.1, 0.1, 0.2, 0.2,
                                        null, null, true)),
                                List.of(new ExamDocument.ExamQuestion("1", List.of(
                                        new ExamDocument.ExamBlock(null, "text", "text", "新文字",
                                                0.1, 0.2, 0.8, 0.05, null, "旧文字", false)))))))),
                List.of());

        ExamDocument assigned = ExamDocumentIds.assignIds(document);

        ExamDocument.ExamBlock image = assigned.pages().get(0).sections().get(0).shared().get(0);
        ExamDocument.ExamBlock text = assigned.pages().get(0).sections().get(0).questions().get(0)
                .blocks().get(0);
        assertThat(image.inline()).isTrue();
        assertThat(text.originalText()).isEqualTo("旧文字");
    }

    @Test
    void should_backfill_missing_ids_for_legacy_documents() {
        UUID imageId = UUID.randomUUID();
        ExamDocument legacy = new ExamDocument(1, List.of(new ExamDocument.ExamPage(imageId, 1, "p.jpg",
                List.of(), List.of(), List.of(new ExamDocument.ExamSection("", List.of(),
                List.of(new ExamDocument.ExamQuestion("1",
                        List.of(new ExamDocument.ExamBlock("text", "text", "1. 题干",
                                0.1, 0.1, 0.8, 0.05, null))))))))); 

        ExamDocument assigned = ExamDocumentIds.assignIds(legacy);

        ExamDocument.ExamQuestion question = assigned.pages().get(0).sections().get(0).questions().get(0);
        assertThat(question.id()).isEqualTo(ExamDocumentIds.questionId(imageId, 0, 0));
        assertThat(question.blocks().get(0).id()).isEqualTo(ExamDocumentIds.blockId(imageId, "s0:q0", 0));
        assertThat(assigned.removedIds()).isEmpty();
    }
}
