package com.triagedeck.learn.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnKnowledgePointView;
import com.triagedeck.learn.api.LearnTextbookDetailView;
import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.repo.LearnTextbookRepository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 导入时的知识点去重：同 code 后者覆盖，不再撞唯一索引返回 500（ADR-0039）。 */
class LearnTextbookServiceTest {

    private final RecordingRepository repository = new RecordingRepository();
    private final LearnTextbookService service = new LearnTextbookService(repository, new LearnProperties());

    @Test
    void should_overwrite_duplicate_knowledge_point_code() {
        service.importTextbook("admin", request(List.of(
                point("M3-1", "旧名称", "旧说明"),
                point("M3-2", "另一个知识点", ""),
                point("M3-1", "新名称", "新说明"))), TextbookSource.UPLOADED);

        assertThat(repository.pointCodes).containsExactly("M3-1", "M3-2");
        assertThat(repository.points).containsExactly("M3-1:新名称", "M3-2:另一个知识点");
    }

    @Test
    void should_export_import_shape_with_nested_chapters_and_content() {
        UUID textbookId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        UUID sectionId = UUID.randomUUID();
        repository.flat = List.of(
                new LearnChapterView(unitId, null, 1, "第一单元", "第一单元", 48, "单元正文", "单元正文", null, null,
                        List.of(new LearnKnowledgePointView(UUID.randomUUID(), "M3-1", "小数乘法", "说明"))),
                new LearnChapterView(sectionId, unitId, 1, "1.1 小节", "第一单元 / 1.1 小节", 0, "",
                        "", null, null, List.of()));
        repository.chunks.put(unitId, "单元正文");
        repository.chunks.put(sectionId, "小节正文");

        LearnTextbookDraft draft = service.export(textbookId);

        assertThat(draft.textbook().subject()).isEqualTo("数学");
        assertThat(draft.chapters()).hasSize(1);
        assertThat(draft.chapters().get(0).title()).isEqualTo("第一单元");
        assertThat(draft.chapters().get(0).content()).isEqualTo("单元正文");
        assertThat(draft.chapters().get(0).knowledgePoints()).hasSize(1);
        assertThat(draft.chapters().get(0).children()).hasSize(1);
        assertThat(draft.chapters().get(0).children().get(0).content()).isEqualTo("小节正文");
        assertThat(draft.warnings()).isEmpty();
    }

    @Test
    void should_require_force_before_deleting_textbook_linked_to_child() {
        UUID textbookId = UUID.randomUUID();
        repository.linked = List.of(new com.triagedeck.learn.api.LearnLinkedChildView(
                UUID.randomUUID(), "小明", UUID.randomUUID(), "三年级上", "数学", "出版社", "2024"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.delete(textbookId, false))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("孩子档案");
        service.delete(textbookId, true);

        assertThat(repository.deleted).containsExactly(textbookId);
    }

    @Test
    void should_allow_deleting_builtin_textbook() {
        UUID textbookId = UUID.randomUUID();
        repository.source = TextbookSource.BUILTIN.name();

        service.delete(textbookId, false);

        assertThat(repository.deleted).containsExactly(textbookId);
    }

    private static LearnTextbookImportRequest request(List<LearnTextbookImportRequest.KnowledgePoint> points) {
        return new LearnTextbookImportRequest(
                new LearnTextbookImportRequest.Textbook("数学", "三年级", "出版社", "2024", "教材"),
                List.of(new LearnTextbookImportRequest.Chapter(
                        "第一单元", "", "", "正文", List.of(), points)));
    }

    private static LearnTextbookImportRequest.KnowledgePoint point(String code, String name, String description) {
        return new LearnTextbookImportRequest.KnowledgePoint(code, name, description);
    }

    private static final class RecordingRepository extends LearnTextbookRepository {

        private final List<String> pointCodes = new ArrayList<>();
        private final List<String> points = new ArrayList<>();
        private final Map<UUID, String> chunks = new java.util.HashMap<>();
        private List<LearnChapterView> flat = List.of();
        private String source = TextbookSource.UPLOADED.name();
        private List<com.triagedeck.learn.api.LearnLinkedChildView> linked = List.of();
        private final List<UUID> deleted = new ArrayList<>();

        RecordingRepository() {
            super(null);
        }

        @Override
        public List<com.triagedeck.learn.api.LearnLinkedChildView> findLinkedChildren(UUID textbookId) {
            return linked;
        }

        @Override
        public boolean deleteTextbook(UUID id) {
            deleted.add(id);
            return true;
        }

        @Override
        public Optional<UUID> findIdByKey(String subject, String grade, String publisher, String edition) {
            return Optional.empty();
        }

        @Override
        public void insertTextbook(UUID id, String subject, String grade, String publisher,
                                   String edition, String title, String source,
                                   String createdBy, Instant now) {
            // 不需要落库：只验证服务层的组装行为
        }

        @Override
        public void insertChapter(UUID id, UUID textbookId, UUID parentId, int ordinal,
                                  String title, String path, Integer pageFrom, Integer pageTo,
                                  Instant now) {
        }

        @Override
        public void insertKnowledgePoint(UUID id, UUID chapterId, String code, String name, String description) {
            pointCodes.add(code);
            points.add(code + ":" + name);
        }

        @Override
        public void insertChunk(UUID id, UUID textbookId, UUID chapterId, UUID knowledgePointId,
                                int ordinal, String content, int charCount) {
        }

        @Override
        public Optional<LearnTextbookDetailView> findTextbook(UUID id) {
            return Optional.of(new LearnTextbookDetailView(id, "数学", "三年级", "出版社", "2024",
                    "教材", source, flat));
        }

        @Override
        public Map<UUID, String> chunkContents(UUID textbookId) {
            return chunks;
        }
    }
}
