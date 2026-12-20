package com.triagedeck.learn.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;
import com.triagedeck.learn.api.LearnAnnotationView;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamQuestionStatusResolverTest {

    @Test
    void should_bind_model_and_manual_annotations_to_questions_by_geometry() {
        UUID imageId = UUID.randomUUID();
        UUID q1 = UUID.randomUUID();
        UUID q2 = UUID.randomUUID();
        ExamDocument document = document(imageId, q1, q2, List.of());

        LearnAnnotationView wrongModel = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "WRONG", "MODEL");
        LearnAnnotationView correctManual = annotation(imageId, 0.1, 0.42, 0.8, 0.16, "CORRECT", "MANUAL");

        ExamDocument result = ExamQuestionStatusResolver.apply(document, List.of(wrongModel, correctManual));

        ExamDocument.ExamQuestion first = question(result, 0);
        ExamDocument.ExamQuestion second = question(result, 1);
        assertThat(first.status()).isEqualTo("WRONG");
        assertThat(first.statusSource()).isEqualTo("MODEL");
        assertThat(second.status()).isEqualTo("CORRECT");
        assertThat(second.statusSource()).isEqualTo("MANUAL");
    }

    @Test
    void should_prefer_manual_annotation_and_ignore_merged_or_deleted() {
        UUID imageId = UUID.randomUUID();
        UUID q1 = UUID.randomUUID();
        UUID q2 = UUID.randomUUID();
        ExamDocument document = document(imageId, q1, q2, List.of());

        LearnAnnotationView wrongModel = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "WRONG", "MODEL");
        LearnAnnotationView wrongManual = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "WRONG", "MANUAL");
        LearnAnnotationView deleted = annotation(imageId, 0.1, 0.42, 0.8, 0.16, "WRONG", "MODEL");
        deleted = new LearnAnnotationView(deleted.id(), deleted.imageId(), deleted.x(), deleted.y(),
                deleted.w(), deleted.h(), deleted.label(), deleted.errorType(), deleted.questionType(),
                "DELETED", deleted.stem(), null, null, null, null, 1.0, "MODEL", "WRONG",
                deleted.questionText(), "", "ORIGINAL", null, null, false);

        ExamDocument result = ExamQuestionStatusResolver.apply(document,
                List.of(wrongModel, wrongManual, deleted));

        assertThat(question(result, 0).status()).isEqualTo("WRONG");
        assertThat(question(result, 0).statusSource()).isEqualTo("MANUAL");
        assertThat(question(result, 1).status()).isNull();
    }

    @Test
    void should_let_manual_correct_override_model_wrong() {
        UUID imageId = UUID.randomUUID();
        UUID q1 = UUID.randomUUID();
        UUID q2 = UUID.randomUUID();
        ExamDocument document = document(imageId, q1, q2, List.of());
        LearnAnnotationView modelWrong = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "WRONG", "MODEL");
        LearnAnnotationView manualCorrect = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "CORRECT", "MANUAL");

        ExamDocument result = ExamQuestionStatusResolver.apply(document,
                List.of(modelWrong, manualCorrect));

        assertThat(question(result, 0).status()).isEqualTo("CORRECT");
        assertThat(question(result, 0).statusSource()).isEqualTo("MANUAL");
    }

    @Test
    void should_apply_override_and_restore_auto_when_override_removed() {
        UUID imageId = UUID.randomUUID();
        UUID q1 = UUID.randomUUID();
        UUID q2 = UUID.randomUUID();
        LearnAnnotationView wrongModel = annotation(imageId, 0.1, 0.1, 0.8, 0.12, "WRONG", "MODEL");

        ExamDocument overridden = document(imageId, q1, q2, List.of(
                new ExamDocument.QuestionStatusOverride(q1, "CORRECT", "2026-12-18T05:00:00Z"),
                new ExamDocument.QuestionStatusOverride(q2, "WRONG", "2026-12-18T05:00:00Z")));
        ExamDocument result = ExamQuestionStatusResolver.apply(overridden, List.of(wrongModel));
        assertThat(question(result, 0).status()).isEqualTo("CORRECT");
        assertThat(question(result, 0).statusSource()).isEqualTo("OVERRIDE");
        assertThat(question(result, 1).status()).isEqualTo("WRONG");
        assertThat(question(result, 1).statusSource()).isEqualTo("OVERRIDE");

        ExamDocument restored = ExamQuestionStatusResolver.apply(
                document(imageId, q1, q2, List.of()), List.of(wrongModel));
        assertThat(question(restored, 0).status()).isEqualTo("WRONG");
        assertThat(question(restored, 0).statusSource()).isEqualTo("MODEL");
    }

    @Test
    void should_bind_cross_page_question_by_page_ordinal() {
        UUID image1 = UUID.randomUUID();
        UUID image2 = UUID.randomUUID();
        UUID q1 = UUID.randomUUID();
        UUID q2 = UUID.randomUUID();
        ExamDocument.ExamPage page1 = new ExamDocument.ExamPage(image1, 1, "p1.jpg", List.of(), List.of(),
                List.of(new ExamDocument.ExamSection("五、完成短文", List.of(),
                        List.of(question(q1, 1, 0.1, 0.1, 0.12)))));
        ExamDocument.ExamPage page2 = new ExamDocument.ExamPage(image2, 2, "p2.jpg", List.of(), List.of(),
                List.of(new ExamDocument.ExamSection("", List.of(),
                        List.of(question(q2, 2, 0.1, 0.1, 0.12)))));
        ExamDocument document = new ExamDocument(ExamDocument.CURRENT_VERSION,
                List.of(page1, page2), List.of(), List.of());
        LearnAnnotationView wrongPage2 = annotation(image2, 0.1, 0.1, 0.8, 0.12, "WRONG", "MODEL");

        ExamDocument result = ExamQuestionStatusResolver.apply(document, List.of(wrongPage2));

        assertThat(question(result, 0).status()).isNull();
        ExamDocument.ExamQuestion second = result.pages().get(1).sections().get(0).questions().get(0);
        assertThat(second.status()).isEqualTo("WRONG");
        assertThat(second.statusSource()).isEqualTo("MODEL");
    }

    @Test
    void should_bind_annotations_to_synthesized_whole_section_questions() {
        UUID imageId = UUID.randomUUID();
        List<OcrMarkupParser.Block> blocks = List.of(
                new OcrMarkupParser.Block("二、听句子,选择与所听句子内容相符的图片。每小题念两遍。", 0.05, 0.05, 0.90, 0.03, "title"),
                new OcrMarkupParser.Block("(共5小题;每小题1分,计5分)", 0.05, 0.09, 0.40, 0.02, "text"),
                new OcrMarkupParser.Block("", 0.05, 0.12, 0.90, 0.12, "image"),
                new OcrMarkupParser.Block("6. 7. B 8. A 9. D 10. C", 0.05, 0.25, 0.90, 0.03, "text"));
        List<ExamDocument.ExamPage> pages = ExamDocumentIds.assignIds(new ExamDocument(
                ExamDocument.CURRENT_VERSION,
                ExamSectionNormalizer.normalize(ExamStructureBuilder.build(imageId, 1, "p.jpg", blocks, Map.of()).pages()),
                List.of(), List.of())).pages();
        ExamDocument document = new ExamDocument(ExamDocument.CURRENT_VERSION, pages, List.of(), List.of());
        LearnAnnotationView wrong = annotation(imageId, 0.05, 0.12, 0.9, 0.12, "WRONG", "MODEL");

        ExamDocument result = ExamQuestionStatusResolver.apply(document, List.of(wrong));

        ExamDocument.ExamSection section = result.pages().get(0).sections().get(0);
        assertThat(section.questions()).hasSize(1);
        assertThat(section.questions().get(0).status()).isEqualTo("WRONG");
        assertThat(section.questions().get(0).statusSource()).isEqualTo("MODEL");
    }

    private static ExamDocument document(UUID imageId, UUID q1, UUID q2,
                                         List<ExamDocument.QuestionStatusOverride> overrides) {
        ExamDocument.ExamPage page = new ExamDocument.ExamPage(imageId, 1, "p.jpg", List.of(), List.of(),
                List.of(new ExamDocument.ExamSection("一、听力", List.of(),
                        List.of(question(q1, 1, 0.1, 0.1, 0.12), question(q2, 1, 0.1, 0.4, 0.16)))));
        return new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(page), List.of(), overrides);
    }

    private static ExamDocument.ExamQuestion question(UUID id, int pageOrdinal, double x, double y, double h) {
        return new ExamDocument.ExamQuestion(id, "1", List.of(
                new ExamDocument.ExamBlock(UUID.randomUUID(), "text", "text", "1. 题干",
                        x, y, 0.8, h, null)), pageOrdinal, null, null);
    }

    private static ExamDocument.ExamQuestion question(ExamDocument document, int index) {
        return document.pages().get(0).sections().get(0).questions().get(index);
    }

    private static LearnAnnotationView annotation(UUID imageId, double x, double y, double w, double h,
                                                  String status, String source) {
        return new LearnAnnotationView(UUID.randomUUID(), imageId, x, y, w, h, "题目", "", "选择",
                status, "", null, null, null, null, 1.0, source, status, "");
    }
}
