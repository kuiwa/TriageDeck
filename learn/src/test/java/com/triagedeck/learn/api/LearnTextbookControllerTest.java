package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnTextbookJobRepository;
import com.triagedeck.learn.repo.LearnTextbookRepository;
import com.triagedeck.learn.service.LearnTextbookJobService;
import com.triagedeck.learn.service.LearnTextbookService;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** 教材端点的路由与序列化（解析任务、能力位），不启动应用上下文（ADR-0041）。 */
class LearnTextbookControllerTest {

    private static final UUID JOB_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final LearnProperties properties = new LearnProperties();
    private final LearnTextbookService service =
            new LearnTextbookService(new EmptyRepository(), properties);
    private final StubJobService jobService = new StubJobService();

    private MockMvc mvc() {
        return MockMvcBuilders
                .standaloneSetup(new LearnTextbookController(service, jobService, properties,
                        new PermissionService("")))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @Test
    void should_create_job_with_accepted_status() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "三年级数学.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "dummy".getBytes());

        mvc().perform(multipart("/api/learn/textbook-jobs").file(file))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(JOB_ID.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.fileName").value("三年级数学.docx"));
    }

    @Test
    void should_return_draft_when_job_is_ready() throws Exception {
        mvc().perform(get("/api/learn/textbook-jobs/" + JOB_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.progress").value(100))
                .andExpect(jsonPath("$.draft.chapters[0].title").value("第一单元 小数乘法"))
                .andExpect(jsonPath("$.draft.warnings[0]").exists());
    }

    @Test
    void should_accept_optional_reference_part() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "book.json", "application/json",
                "{\"pages\":[]}".getBytes());
        MockMultipartFile reference = new MockMultipartFile("reference", "book.md", "text/markdown",
                "# 第一单元".getBytes());

        mvc().perform(multipart("/api/learn/textbook-jobs").file(file).file(reference))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void should_return_reference_markdown_for_uploaded_job() throws Exception {
        mvc().perform(get("/api/learn/textbook-jobs/" + JOB_ID + "/reference"))
                .andExpect(status().isOk());

        mvc().perform(get("/api/learn/textbook-jobs/" + UUID.randomUUID() + "/reference"))
                .andExpect(status().isNotFound());
    }

    @Test
    void should_return_404_for_unknown_job() throws Exception {
        mvc().perform(get("/api/learn/textbook-jobs/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());

        mvc().perform(delete("/api/learn/textbook-jobs/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void should_report_can_curate_for_admin_only() throws Exception {
        mvc().perform(get("/api/learn/capabilities").with(actor("admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCurate").value(true));

        mvc().perform(get("/api/learn/capabilities").with(actor("learner")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canCurate").value(false));
    }

    private static RequestPostProcessor actor(String role) {
        return request -> {
            CurrentActor current = new CurrentActor(role, "subject-" + role, List.of(role));
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(current, null, List.of()));
            return request;
        };
    }

    /** 只验证路由与序列化：任务生命周期在 {@code LearnTextbookJobServiceTest} 里覆盖。 */
    private static final class StubJobService extends LearnTextbookJobService {

        private final Instant now = Instant.parse("2026-12-11T00:00:00Z");

        StubJobService() {
            super(new LearnTextbookJobRepository(null), null, null, new LearnProperties(), null);
        }

        @Override
        public LearnTextbookJobView create(CurrentActor actor, MultipartFile file, MultipartFile reference) {
            return new LearnTextbookJobView(JOB_ID, "三年级数学.docx", 5L, "PENDING", 0, "",
                    "", now, now);
        }

        @Override
        public LearnTextbookJobDetail detail(CurrentActor actor, UUID jobId) {
            if (!JOB_ID.equals(jobId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            LearnTextbookDraft draft = new LearnTextbookDraft(
                    new LearnTextbookImportRequest.Textbook("", "", "", "", "三年级数学"),
                    List.of(new LearnTextbookImportRequest.Chapter("第一单元 小数乘法", null, "", "",
                            List.of(), List.of())),
                    List.of("请补全学科与年级"));
            return new LearnTextbookJobDetail(JOB_ID, "三年级数学.docx", 5L, "READY", 100, "",
                    "", now, now, draft);
        }

        @Override
        public String reference(CurrentActor actor, UUID jobId) {
            if (!JOB_ID.equals(jobId)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            return "# 第一单元\n\n正文\n";
        }

        @Override
        public void delete(CurrentActor actor, UUID jobId) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 解析/能力位测试不触库：写操作都是空实现。 */
    private static final class EmptyRepository extends LearnTextbookRepository {

        EmptyRepository() {
            super(null);
        }

        @Override
        public Optional<UUID> findIdByKey(String subject, String grade, String publisher, String edition) {
            return Optional.empty();
        }

        @Override
        public Optional<LearnTextbookDetailView> findTextbook(UUID id) {
            return Optional.empty();
        }

        @Override
        public void insertTextbook(UUID id, String subject, String grade, String publisher,
                                   String edition, String title, String source,
                                   String createdBy, java.time.Instant now) {
        }

        @Override
        public void insertChapter(UUID id, UUID textbookId, UUID parentId, int ordinal,
                                  String title, String path, Integer pageFrom, Integer pageTo,
                                  java.time.Instant now) {
        }

        @Override
        public void insertChunk(UUID id, UUID textbookId, UUID chapterId, UUID knowledgePointId,
                                int ordinal, String content, int charCount) {
        }
    }
}
