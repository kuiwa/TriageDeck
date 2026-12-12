package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookJobDetail;
import com.triagedeck.learn.api.LearnTextbookJobView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.LearnTextbookJobStatus;
import com.triagedeck.learn.repo.LearnTextbookJobRepository;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 教材文档上传解析任务（ADR-0041）。
 *
 * <p>上传只做「流式落盘 + 建任务行」，解析在虚拟线程上执行：大文件（可达 100MB）同步解析
 * 会占满 HTTP 线程，失败后也无从得知原因。进度与错误写库，前端轮询。</p>
 *
 * <p>解析结束后（无论成败）立即删除原文件：草稿已经入库，几十上百 MB 的文档不必留在卷上。</p>
 */
@Service
public class LearnTextbookJobService {

    private static final Logger log = LoggerFactory.getLogger(LearnTextbookJobService.class);

    private static final int MAX_LIST_LIMIT = 50;
    private static final int DEFAULT_LIST_LIMIT = 20;
    /** 解析停滞多久视为被重启中断。 */
    private static final Duration STALE_AFTER = Duration.ofMinutes(30);
    /** 崩溃残留文件的保留时间。 */
    private static final Duration ORPHAN_FILE_AGE = Duration.ofHours(1);
    /** 进度每次至少前进这么多才写库，避免逐页 UPDATE。 */
    private static final int PROGRESS_STEP = 5;

    private final LearnTextbookJobRepository repository;
    private final LearnUploadStore uploadStore;
    private final LearnTextbookParseService parseService;
    private final LearnProperties properties;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public LearnTextbookJobService(LearnTextbookJobRepository repository,
                                   LearnUploadStore uploadStore,
                                   LearnTextbookParseService parseService,
                                   LearnProperties properties,
                                   ObjectMapper objectMapper) {
        this.repository = repository;
        this.uploadStore = uploadStore;
        this.parseService = parseService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** 服务重启后把停滞任务置为失败，并清理崩溃残留的文档。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverStaleJobs() {
        int failed = repository.failStaleParsing(Instant.now().minus(STALE_AFTER));
        if (failed > 0) {
            log.info("action=learn_textbook_job_recovered count={}", failed);
        }
        int removed = uploadStore.pruneStaleJobFiles(ORPHAN_FILE_AGE);
        if (removed > 0) {
            log.info("action=learn_textbook_job_orphans_removed count={}", removed);
        }
    }

    /** 建任务：流式落盘后立即返回，解析在后台执行。 */
    public LearnTextbookJobView create(CurrentActor actor, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String fileName = safeFileName(file.getOriginalFilename());
        String extension = extensionOf(fileName);
        if (extension == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "只支持 .docx 与 .pdf；其它格式请改用 JSON 导入");
        }
        if (file.getSize() > properties.getMaxDocumentBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "文件超过 " + megabytes(properties.getMaxDocumentBytes()) + "MB 上限");
        }
        UUID jobId = UUID.randomUUID();
        LearnUploadStore.StoredFile stored;
        try (InputStream in = file.getInputStream()) {
            stored = uploadStore.saveJobDocument(jobId, extension, in, properties.getMaxDocumentBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read upload", e);
        } catch (LearnUploadStore.DocumentTooLargeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "文件超过 " + megabytes(properties.getMaxDocumentBytes()) + "MB 上限");
        }
        Instant now = Instant.now();
        repository.insert(jobId, actor.subject(), fileName,
                file.getContentType() == null ? "" : file.getContentType(),
                stored.byteSize(), stored.relativePath(), now);
        executor.submit(() -> run(jobId));
        log.info("action=learn_textbook_job_created jobId={} bytes={}", jobId, stored.byteSize());
        return view(repository.find(jobId).orElseThrow());
    }

    public LearnTextbookJobDetail detail(CurrentActor actor, UUID jobId) {
        LearnTextbookJobRepository.JobRow job = repository.find(jobId, actor.subject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        LearnTextbookDraft draft = null;
        if (LearnTextbookJobStatus.READY.name().equals(job.status()) && job.draftJson() != null) {
            try {
                draft = objectMapper.readValue(job.draftJson(), LearnTextbookDraft.class);
            } catch (JsonProcessingException e) {
                log.warn("action=learn_textbook_job_draft_unreadable jobId={}", jobId);
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        }
        return new LearnTextbookJobDetail(job.id(), job.fileName(), job.byteSize(), job.status(),
                job.progress(), job.message(), job.createdAt(), job.updatedAt(), draft);
    }

    public List<LearnTextbookJobView> list(CurrentActor actor, int limit) {
        int effective = limit < 1 ? DEFAULT_LIST_LIMIT : Math.min(limit, MAX_LIST_LIMIT);
        return repository.findRecent(actor.subject(), effective).stream().map(LearnTextbookJobService::view)
                .toList();
    }

    public void delete(CurrentActor actor, UUID jobId) {
        if (!repository.delete(jobId, actor.subject())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        uploadStore.deleteJob(jobId);
    }

    /** 后台线程：解析 → 写草稿 → 删原文件；任何异常都转成可读的失败原因。 */
    void run(UUID jobId) {
        LearnTextbookJobRepository.JobRow job = repository.find(jobId).orElse(null);
        if (job == null) {
            return;
        }
        try {
            repository.updateState(jobId, LearnTextbookJobStatus.PARSING.name(), 5, "", Instant.now());
            int[] lastSaved = {5};
            String storagePath = job.storagePath();
            LearnParsedDocument parsed = parseService.parse(
                    uploadStore.resolveJobFile(storagePath), job.fileName(), job.contentType(),
                    progress -> {
                        int value = Math.min(95, 10 + progress * 85 / 100);
                        if (value - lastSaved[0] >= PROGRESS_STEP) {
                            lastSaved[0] = value;
                            repository.updateState(jobId, LearnTextbookJobStatus.PARSING.name(), value,
                                    "", Instant.now());
                        }
                    });
            LearnTextbookDraft draft = parseService.toDraft(parsed);
            if (draft.chapters().isEmpty()) {
                throw new EmptyDocumentException();
            }
            repository.updateReady(jobId, objectMapper.writeValueAsString(draft),
                    objectMapper.writeValueAsString(draft.warnings()), Instant.now());
            log.info("action=learn_textbook_job_ready jobId={} chapters={}", jobId, draft.chapters().size());
        } catch (Exception e) {
            String message = failureMessage(e);
            log.warn("action=learn_textbook_job_failed jobId={} reason={}", jobId,
                    e.getClass().getSimpleName());
            repository.updateState(jobId, LearnTextbookJobStatus.FAILED.name(), 0, message, Instant.now());
        } finally {
            uploadStore.deleteJob(jobId);
        }
    }

    private static String failureMessage(Exception e) {
        if (e instanceof PdfTextbookParser.PdfPageLimitExceededException limit) {
            return "PDF 共 " + limit.pages() + " 页，超过 " + limit.limit() + " 页上限，请拆分后上传";
        }
        if (e instanceof LearnTextbookParseService.OcrUnavailableException unavailable) {
            return "该 PDF 有 " + unavailable.pages() + " 页是扫描图片（没有文字层），需要视觉模型 OCR；"
                    + "请先在服务端配置 AI_VISION_MODEL 后重试，或改用带文字层的 PDF / .docx";
        }
        if (e instanceof LearnTextbookParseService.OcrPageLimitExceededException limit) {
            return "该 PDF 有 " + limit.pages() + " 页需要 OCR，超过单本 " + limit.limit()
                    + " 页上限，请拆分后上传";
        }
        if (e instanceof LearnTextbookParseService.OcrFailedException) {
            return "扫描页识别失败（视觉模型未返回可用文字），请稍后重试或改用带文字层的 PDF / .docx";
        }
        if (e instanceof DocxTextbookParser.TextTooLargeException tooLarge) {
            return "文档正文超过 " + (tooLarge.limit() / 10000) + " 万字，请拆分后上传";
        }
        if (e instanceof LearnTextbookParseService.UnsupportedDocumentException unsupported) {
            return unsupported.getMessage();
        }
        if (e instanceof EmptyDocumentException) {
            return "文档里没有可导入的文字，请检查文件内容";
        }
        if (e instanceof IOException) {
            return "文档解析失败，可能是文件损坏或已加密；可另存为 .docx 后重试";
        }
        return "解析失败（" + e.getClass().getSimpleName() + "），请重试或改用 JSON 导入";
    }

    private static LearnTextbookJobView view(LearnTextbookJobRepository.JobRow job) {
        return new LearnTextbookJobView(job.id(), job.fileName(), job.byteSize(), job.status(),
                job.progress(), job.message(), job.createdAt(), job.updatedAt());
    }

    private static String safeFileName(String name) {
        if (name == null || name.isBlank()) {
            return "document";
        }
        String cleaned = name.replace('\\', '/');
        cleaned = cleaned.substring(cleaned.lastIndexOf('/') + 1).strip();
        cleaned = cleaned.replaceAll("[\\p{Cntrl}]", "");
        if (cleaned.isBlank()) {
            return "document";
        }
        return cleaned.length() <= 200 ? cleaned : cleaned.substring(cleaned.length() - 200);
    }

    /** 只接受 .docx / .pdf（大小写不敏感），其它格式在落盘前拒绝。 */
    private static String extensionOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".docx")) {
            return ".docx";
        }
        if (lower.endsWith(".pdf")) {
            return ".pdf";
        }
        return null;
    }

    private static long megabytes(long bytes) {
        return bytes / (1024 * 1024);
    }

    /** 解析出来没有任何章节（空文档 / 全是图片）。 */
    private static final class EmptyDocumentException extends RuntimeException {
    }
}
