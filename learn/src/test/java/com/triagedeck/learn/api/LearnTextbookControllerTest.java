package com.triagedeck.learn.api;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnTextbookRepository;
import com.triagedeck.learn.service.LearnTextbookParseService;
import com.triagedeck.learn.service.LearnTextbookService;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 教材端点的路由与序列化（解析、能力位），不启动应用上下文（ADR-0039）。 */
class LearnTextbookControllerTest {

    private final LearnProperties properties = new LearnProperties();
    private final LearnTextbookService service =
            new LearnTextbookService(new EmptyRepository(), properties);
    private final LearnTextbookParseService parseService = new LearnTextbookParseService(properties);

    private MockMvc mvc() {
        return MockMvcBuilders
                .standaloneSetup(new LearnTextbookController(service, parseService, properties,
                        new PermissionService("")))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
    }

    @Test
    void should_parse_docx_into_draft() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "三年级数学.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx());

        mvc().perform(multipart("/api/learn/textbooks/parse").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.textbook.title").value("三年级数学"))
                .andExpect(jsonPath("$.chapters[0].title").value("第一单元 小数乘法"))
                .andExpect(jsonPath("$.chapters[0].children[0].title").value("1.1 小数乘整数"))
                .andExpect(jsonPath("$.warnings[0]").exists());
    }

    @Test
    void should_reject_unsupported_document_type() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain",
                "hello".getBytes());

        mvc().perform(multipart("/api/learn/textbooks/parse").file(file))
                .andExpect(status().isBadRequest());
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

    private static byte[] docx() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            paragraph(document, "第一单元 小数乘法", "Heading1");
            paragraph(document, "先按整数乘法计算，再点小数点。", null);
            paragraph(document, "1.1 小数乘整数", "Heading2");
            paragraph(document, "3.5 × 4 = 14。", null);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }

    private static void paragraph(XWPFDocument document, String text, String style) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.createRun().setText(text);
        if (style != null) {
            paragraph.setStyle(style);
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
                                  String title, String path, java.time.Instant now) {
        }

        @Override
        public void insertChunk(UUID id, UUID textbookId, UUID chapterId, UUID knowledgePointId,
                                int ordinal, String content, int charCount) {
        }
    }
}
