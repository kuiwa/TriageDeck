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
