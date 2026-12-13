package com.triagedeck.learn.service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTextbookJobDetail;
import com.triagedeck.learn.api.LearnTextbookJobView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnTextbookJobRepository;
import com.triagedeck.security.auth.CurrentActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** 教材解析任务的生命周期（ADR-0041）：落盘 → 后台解析 → 草稿入库 → 删原文件。 */
class LearnTextbookJobServiceTest {

    private static final CurrentActor ADMIN = new CurrentActor("admin", "subject-admin", List.of("admin"));

    @TempDir
    Path tempDir;

    private InMemoryJobRepository repository;
    private LearnUploadStore uploadStore;
    private LearnTextbookJobService service;
    private StubModelGateway gateway;

    @BeforeEach
    void setUp() {
        LearnProperties properties = new LearnProperties();
        properties.setUploadDir(tempDir.toString());
        repository = new InMemoryJobRepository();
        uploadStore = new LearnUploadStore(properties);
        uploadStore.initialize();
        gateway = new StubModelGateway(true, "vision");
        service = service(properties, gateway);
    }

    private LearnTextbookJobService service(LearnProperties properties, StubModelGateway modelGateway) {
        return new LearnTextbookJobService(repository, uploadStore,
                new LearnTextbookParseService(properties,
                        new VisionOcrClient(modelGateway, new ObjectMapper()), new ObjectMapper()),
                properties, new ObjectMapper());
    }

    @Test
    void should_parse_document_in_background_and_store_draft() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "三年级数学.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx());

        LearnTextbookJobView created = service.create(ADMIN, file, null);
        LearnTextbookJobDetail finished = awaitStatus(created.id(), "READY");

        assertThat(finished.progress()).isEqualTo(100);
        assertThat(finished.draft()).isNotNull();
        assertThat(finished.draft().chapters()).isNotEmpty();
        assertThat(finished.draft().chapters().get(0).title()).isEqualTo("第一单元 小数乘法");
        assertThat(finished.draft().warnings()).isNotEmpty();
        assertThat(jobFiles()).isEmpty();
    }

    @Test
    void should_parse_scanned_pdf_with_vision_model_ocr() throws Exception {
        gateway.replyImages((prompt, image) -> Optional.of("""
                {"blocks":[{"level":1,"text":"第一单元 分数"},{"level":0,"text":"把一个圆平均分成 8 份。"}]}
                """));
        MockMultipartFile file = new MockMultipartFile("file", "扫描版.pdf", "application/pdf",
                PdfFixtures.imagePdf());

        LearnTextbookJobView created = service.create(ADMIN, file, null);
        LearnTextbookJobDetail finished = awaitStatus(created.id(), "READY");

        assertThat(finished.draft()).isNotNull();
        assertThat(finished.draft().chapters().get(0).title()).isEqualTo("第一单元 分数");
        assertThat(finished.draft().warnings()).anyMatch(warning -> warning.contains("扫描图片"));
        assertThat(jobFiles()).isEmpty();
    }

    @Test
    void should_fail_scanned_pdf_with_vision_model_hint_when_not_configured() throws Exception {
        LearnProperties properties = new LearnProperties();
        properties.setUploadDir(tempDir.toString());
        service = service(properties, new StubModelGateway(true, ""));
        MockMultipartFile file = new MockMultipartFile("file", "扫描版.pdf", "application/pdf",
                PdfFixtures.imagePdf());

        LearnTextbookJobView created = service.create(ADMIN, file, null);
        LearnTextbookJobDetail finished = awaitStatus(created.id(), "FAILED");

        assertThat(finished.message()).contains("扫描图片").contains("AI_VISION_MODEL");
        assertThat(jobFiles()).isEmpty();
    }

    @Test
    void should_parse_mineru_json_with_reference_markdown() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "book.json", "application/json",
                mineruJson().getBytes(StandardCharsets.UTF_8));
        MockMultipartFile reference = new MockMultipartFile("reference", "book.md", "text/markdown",
                "# 第一单元\n\n## 1 春\n".getBytes(StandardCharsets.UTF_8));

        LearnTextbookJobView created = service.create(ADMIN, file, reference);
        LearnTextbookJobDetail finished = awaitStatus(created.id(), "READY");

        assertThat(created.referenceName()).isEqualTo("book.md");
        assertThat(finished.draft()).isNotNull();
        assertThat(finished.draft().chapters()).hasSize(2);
        assertThat(finished.draft().chapters().get(0).title()).isEqualTo("第一单元");
        assertThat(finished.draft().chapters().get(0).children().get(0).title()).isEqualTo("1 春");
        // 结构归一后单元不生成知识点，课文与栏目各一个
        assertThat(finished.draft().stats().knowledgePoints()).isPositive();
        assertThat(finished.draft().chapters().get(0).pageFrom()).isEqualTo(7);
        assertThat(finished.draft().warnings())
                .anyMatch(warning -> warning.contains("参考 Markdown"));
        // 主文件解析结束即删，参考 Markdown 保留到任务删除
        assertThat(jobFiles()).isEmpty();
        assertThat(service.reference(ADMIN, created.id())).contains("第一单元");
    }

    @Test
    void should_reject_non_markdown_reference() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "book.json", "application/json",
                mineruJson().getBytes(StandardCharsets.UTF_8));
        MockMultipartFile reference = new MockMultipartFile("reference", "book.txt", "text/plain",
                "x".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.create(ADMIN, file, reference))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("md");
        assertThat(repository.rows).isEmpty();
    }

    @Test
    void should_mark_job_failed_with_readable_message_on_broken_file() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "broken.pdf", "application/pdf",
                "not a pdf".getBytes());

        LearnTextbookJobView created = service.create(ADMIN, file, null);
        LearnTextbookJobDetail finished = awaitStatus(created.id(), "FAILED");

        assertThat(finished.progress()).isZero();
        assertThat(finished.message()).contains("解析失败").contains("损坏");
        assertThat(jobFiles()).isEmpty();
    }

    @Test
    void should_reject_unsupported_extension_before_writing_file() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "notes.txt", "text/plain",
                "hello".getBytes());

        assertThatThrownBy(() -> service.create(ADMIN, file, null))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(repository.rows).isEmpty();
        assertThat(jobFiles()).isEmpty();
    }

    @Test
    void should_hide_job_from_other_users() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "三年级数学.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx());
        UUID jobId = service.create(ADMIN, file, null).id();
        CurrentActor other = new CurrentActor("admin", "subject-other", List.of("admin"));

        assertThatThrownBy(() -> service.detail(other, jobId))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void should_delete_job_and_draft() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "三年级数学.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", docx());
        UUID jobId = service.create(ADMIN, file, null).id();
        awaitStatus(jobId, "READY");

        service.delete(ADMIN, jobId);

        assertThat(repository.rows).isEmpty();
        assertThatThrownBy(() -> service.detail(ADMIN, jobId))
                .isInstanceOf(ResponseStatusException.class);
    }

    private LearnTextbookJobDetail awaitStatus(UUID jobId, String status) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            LearnTextbookJobDetail detail = service.detail(ADMIN, jobId);
            if (status.equals(detail.status())) {
                return detail;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("job " + jobId + " did not reach " + status);
    }

    private List<Path> jobFiles() throws Exception {
        Path root = tempDir.resolve("textbook-jobs");
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).toList();
        }
    }

    /** MinerU 旧版 middle.json 的最小形状：目录 + 前置页 + 一个单元一篇课文。 */
    private static String mineruJson() {
        return """
                {"pdf_info":[
                  {"page_idx":0,"para_blocks":[
                    {"type":"title","level":1,"lines":[{"spans":[{"type":"text","content":"目 录"}]}]},
                    {"type":"text","lines":[{"spans":[{"type":"text","content":"第一单元 …… 2"}]}]}
                  ]},
                  {"page_idx":6,"para_blocks":[
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"第一单元"}]}]},
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"1 春"}]}]},
                    {"type":"text","lines":[{"spans":[{"type":"text","content":"盼望着，东风来了。"}]}]},
                    {"type":"image","blocks":[]}
                  ]},
                  {"page_idx":8,"para_blocks":[
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"第二单元"}]}]},
                    {"type":"title","level":2,"lines":[{"spans":[{"type":"text","content":"5 秋天的怀念"}]}]}
                  ]}
                ]}
                """;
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

    /** 内存仓库：测试只关心状态流转，不依赖数据库。 */
    private static final class InMemoryJobRepository extends LearnTextbookJobRepository {

        private final Map<UUID, JobRow> rows = new LinkedHashMap<>();

        InMemoryJobRepository() {
            super(null);
        }

        @Override
        public void insert(UUID id, String ownerSubject, String fileName, String contentType,
                           long byteSize, String storagePath, String referenceName,
                           String referencePath, Instant now) {
            rows.put(id, new JobRow(id, ownerSubject, fileName, contentType, byteSize, storagePath,
                    "PENDING", 0, "", null, "[]", referenceName, referencePath, now, now));
        }

        @Override
        public void updateState(UUID id, String status, int progress, String message, Instant now) {
            JobRow row = rows.get(id);
            rows.put(id, new JobRow(row.id(), row.ownerSubject(), row.fileName(), row.contentType(),
                    row.byteSize(), row.storagePath(), status, progress, message, row.draftJson(),
                    row.warningsJson(), row.referenceName(), row.referencePath(),
                    row.createdAt(), now));
        }

        @Override
        public void updateReady(UUID id, String draftJson, String warningsJson, Instant now) {
            JobRow row = rows.get(id);
            rows.put(id, new JobRow(row.id(), row.ownerSubject(), row.fileName(), row.contentType(),
                    row.byteSize(), row.storagePath(), "READY", 100, "", draftJson, warningsJson,
                    row.referenceName(), row.referencePath(), row.createdAt(), now));
        }

        @Override
        public Optional<JobRow> find(UUID id, String ownerSubject) {
            return Optional.ofNullable(rows.get(id)).filter(row -> row.ownerSubject().equals(ownerSubject));
        }

        @Override
        public Optional<JobRow> find(UUID id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public List<JobRow> findRecent(String ownerSubject, int limit) {
            List<JobRow> matching = new ArrayList<>(rows.values().stream()
                    .filter(row -> row.ownerSubject().equals(ownerSubject)).toList());
            matching.sort(Comparator.comparing(JobRow::createdAt).reversed());
            return matching.size() <= limit ? matching : matching.subList(0, limit);
        }

        @Override
        public boolean delete(UUID id, String ownerSubject) {
            JobRow row = rows.get(id);
            if (row == null || !row.ownerSubject().equals(ownerSubject)) {
                return false;
            }
            rows.remove(id);
            return true;
        }

        @Override
        public int failStaleParsing(Instant cutoff) {
            return 0;
        }
    }
}
