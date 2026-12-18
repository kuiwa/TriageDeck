package com.triagedeck.learn.service;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.ExamDocument;
import com.triagedeck.learn.repo.LearnExamRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class LearnExamServiceTest {

    @Test
    void should_persist_removed_ids_and_allow_restore() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(json(objectMapper, imageId, questionId, blockId));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        ExamDocument removed = service.setRemoved(taskId, questionId, true);
        assertThat(removed.removedIds()).containsExactly(questionId);

        ExamDocument restored = service.setRemoved(taskId, questionId, false);
        assertThat(restored.removedIds()).isEmpty();

        assertThatThrownBy(() -> service.setRemoved(taskId, UUID.randomUUID(), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_remove_and_restore_section() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(json(objectMapper, imageId, questionId, blockId));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        UUID sectionId = service.loadDocument(taskId).pages().get(0).sections().get(0).id();
        ExamDocument removed = service.setRemoved(taskId, sectionId, true);
        assertThat(removed.removedIds()).containsExactly(sectionId);

        ExamDocument restored = service.setRemoved(taskId, sectionId, false);
        assertThat(restored.removedIds()).isEmpty();
    }

    @Test
    void should_edit_block_text_keep_original_and_restore() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(json(objectMapper, imageId, questionId, blockId));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        ExamDocument edited = service.updateBlock(taskId, blockId, "新题干", null, null, false);
        ExamDocument.ExamBlock block = edited.pages().get(0).intro().get(0);
        assertThat(block.text()).isEqualTo("新题干");
        assertThat(block.originalText()).isEqualTo("页首");

        ExamDocument restored = service.updateBlock(taskId, blockId, null, null, null, true);
        ExamDocument.ExamBlock restoredBlock = restored.pages().get(0).intro().get(0);
        assertThat(restoredBlock.text()).isEqualTo("页首");
        assertThat(restoredBlock.originalText()).isNull();
    }

    @Test
    void should_toggle_inline_and_reorder_blocks() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            ExamDocument doc = new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(
                    new ExamDocument.ExamPage(imageId, 1, "p.jpg", List.of(), List.of(),
                            List.of(new ExamDocument.ExamSection("", List.of(
                                    new ExamDocument.ExamBlock(firstId, "image", "image", "",
                                            0.1, 0.1, 0.2, 0.2, null),
                                    new ExamDocument.ExamBlock(secondId, "image", "image", "",
                                            0.1, 0.4, 0.2, 0.2, null)),
                                    List.of())))), List.of());
            stored = new AtomicReference<>(objectMapper.writeValueAsString(doc));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        ExamDocument inline = service.updateBlock(taskId, firstId, null, true, null, false);
        assertThat(inline.pages().get(0).sections().get(0).shared().get(0).inline()).isTrue();

        ExamDocument moved = service.updateBlock(taskId, firstId, null, null, "down", false);
        assertThat(moved.pages().get(0).sections().get(0).shared().get(0).id()).isEqualTo(secondId);
        assertThat(moved.pages().get(0).sections().get(0).shared().get(1).id()).isEqualTo(firstId);
    }

    @Test
    void should_add_text_block_to_section_and_question() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(json(objectMapper, imageId, questionId, blockId));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        UUID sectionId = service.loadDocument(taskId).pages().get(0).sections().get(0).id();
        ExamDocument withShared = service.addBlock(taskId, sectionId, null, "补充说明");
        assertThat(withShared.pages().get(0).sections().get(0).shared())
                .extracting(ExamDocument.ExamBlock::text).containsExactly("补充说明");

        ExamDocument withQuestionText = service.addBlock(taskId, questionId, null, "追加文字");
        assertThat(withQuestionText.pages().get(0).sections().get(0).questions().get(0).blocks())
                .extracting(ExamDocument.ExamBlock::text).containsExactly("1. 题干", "追加文字");
    }

    @Test
    void should_persist_question_status_override_and_clear_to_auto() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(json(objectMapper, imageId, questionId, blockId));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        ExamDocument wrong = service.setQuestionStatus(taskId, questionId, "WRONG");
        assertThat(wrong.statusOverrides()).singleElement().satisfies(override -> {
            assertThat(override.questionId()).isEqualTo(questionId);
            assertThat(override.status()).isEqualTo("WRONG");
        });

        ExamDocument restored = service.setQuestionStatus(taskId, questionId, "AUTO");
        assertThat(restored.statusOverrides()).isEmpty();

        assertThatThrownBy(() -> service.setQuestionStatus(taskId, questionId, "BOGUS"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.setQuestionStatus(taskId, UUID.randomUUID(), "WRONG"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_derive_question_status_from_annotations() {
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        ExamDocument document;
        try {
            document = objectMapper.readValue(json(objectMapper, imageId, questionId, blockId),
                    ExamDocument.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamService service = new LearnExamService(mock(LearnExamRepository.class), null, null,
                objectMapper);
        com.triagedeck.learn.api.LearnAnnotationView annotation =
                new com.triagedeck.learn.api.LearnAnnotationView(UUID.randomUUID(), imageId,
                        0.1, 0.1, 0.8, 0.05, "题目", "", "选择", "WRONG", "", null, null, null,
                        null, 1.0, "MODEL", "WRONG", "");

        ExamDocument enriched = service.applyQuestionStatuses(document, java.util.List.of(annotation));

        ExamDocument.ExamQuestion question = enriched.pages().get(0).sections().get(0)
                .questions().get(0);
        assertThat(question.status()).isEqualTo("WRONG");
        assertThat(question.statusSource()).isEqualTo("MODEL");
    }

    @Test
    void should_derive_clean_text_and_persist_handwriting_restore() {
        UUID taskId = UUID.randomUUID();
        UUID imageId = UUID.randomUUID();
        UUID questionId = UUID.randomUUID();
        UUID blockId = UUID.randomUUID();
        ObjectMapper objectMapper = new ObjectMapper();
        AtomicReference<String> stored;
        try {
            stored = new AtomicReference<>(jsonWithBlock(objectMapper, imageId, questionId, blockId,
                    "(B) 11. What's Sarah like?"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        LearnExamRepository repo = mock(LearnExamRepository.class);
        when(repo.findDocuments(any())).thenAnswer(invocation ->
                List.of(new LearnExamRepository.DocumentRow(imageId, stored.get())));
        doAnswer(invocation -> {
            stored.set(invocation.getArgument(2));
            return null;
        }).when(repo).saveDocument(any(), any(), anyString(), any());
        LearnExamService service = new LearnExamService(repo, null, null, objectMapper);

        ExamDocument loaded = service.loadDocument(taskId);
        ExamDocument.ExamBlock block = loaded.pages().get(0).sections().get(0).questions().get(0).blocks().get(0);
        assertThat(block.text()).isEqualTo("(B) 11. What's Sarah like?");
        assertThat(block.cleanText()).isEqualTo("11. What's Sarah like?");

        ExamDocument restored = service.setHandwritingRestored(taskId, blockId, true);
        assertThat(restored.handwritingRestoredIds()).containsExactly(blockId);
        assertThat(restored.pages().get(0).sections().get(0).questions().get(0).blocks().get(0).cleanText())
                .isNull();

        ExamDocument cleanedAgain = service.setHandwritingRestored(taskId, blockId, false);
        assertThat(cleanedAgain.handwritingRestoredIds()).isEmpty();
        assertThat(cleanedAgain.pages().get(0).sections().get(0).questions().get(0).blocks().get(0).cleanText())
                .isEqualTo("11. What's Sarah like?");
    }

    private static String jsonWithBlock(ObjectMapper mapper, UUID imageId, UUID questionId, UUID blockId,
                                        String text) throws Exception {
        ExamDocument doc = new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(
                new ExamDocument.ExamPage(imageId, 1, "p.jpg", List.of(), List.of(),
                        List.of(new ExamDocument.ExamSection(UUID.randomUUID(), "三、听力", "section", "", 1, 1,
                                List.of(), List.of(new ExamDocument.ExamQuestion(questionId, "11",
                                        List.of(new ExamDocument.ExamBlock(blockId, "text", "text", text,
                                                0.1, 0.1, 0.8, 0.05, null)))))))),
                List.of());
        return mapper.writeValueAsString(doc);
    }

    private static String json(ObjectMapper mapper, UUID imageId, UUID questionId, UUID blockId) throws Exception {
        ExamDocument doc = new ExamDocument(ExamDocument.CURRENT_VERSION, List.of(
                new ExamDocument.ExamPage(imageId, 1, "p.jpg",
                        List.of(),
                        List.of(new ExamDocument.ExamBlock(blockId, "text", "text", "页首",
                                0.1, 0.01, 0.8, 0.03, null)),
                        List.of(new ExamDocument.ExamSection("", List.of(),
                                List.of(new ExamDocument.ExamQuestion(questionId, "1",
                                        List.of(new ExamDocument.ExamBlock(UUID.randomUUID(), "text", "text",
                                                "1. 题干", 0.1, 0.1, 0.8, 0.05, null)))))))),
                List.of());
        return mapper.writeValueAsString(doc);
    }
}
