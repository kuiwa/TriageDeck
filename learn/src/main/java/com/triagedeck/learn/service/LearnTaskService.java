package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.LearnAnnotationRequest;
import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnImageDiagnosticsView;
import com.triagedeck.learn.api.LearnRetrievalCandidate;
import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnGradeView;
import com.triagedeck.learn.api.LearnImageView;
import com.triagedeck.learn.api.LearnTaskCreateRequest;
import com.triagedeck.learn.api.LearnTaskPage;
import com.triagedeck.learn.api.LearnTaskSummaryView;
import com.triagedeck.learn.api.LearnTaskStatsView;
import com.triagedeck.learn.api.LearnTaskView;
import com.triagedeck.learn.api.LearnUnitView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.AnnotationSource;
import com.triagedeck.learn.domain.LearnTaskStatus;
import com.triagedeck.learn.repo.LearnSummaryRepository;
import com.triagedeck.learn.repo.LearnTaskRepository;
import com.triagedeck.learn.repo.LearnTextbookRepository;
import com.triagedeck.platform.model.ModelGateway;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 上传任务（一次试卷/作业）与标注。
 *
 * <p>任务所有权一律按 JWT subject 校验；图片存磁盘，数据库只存相对路径。
 * 分析在虚拟线程上异步执行，进度写入 {@code learn_upload_task.progress}，前端轮询。</p>
 */
@Service
public class LearnTaskService {

    private static final Logger log = LoggerFactory.getLogger(LearnTaskService.class);

    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final int MAX_PAGE_SIZE = 100;

    private final LearnTaskRepository taskRepository;
    private final LearnSummaryRepository summaryRepository;
    private final LearnTextbookRepository textbookRepository;
    private final LearnProfileService profileService;
    private final LearnUploadStore uploadStore;
    private final LearnAnalysisService analysisService;
    private final LearnRetrievalService retrievalService;
    private final ModelGateway modelGateway;
    private final LearnProperties properties;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public LearnTaskService(LearnTaskRepository taskRepository,
                            LearnSummaryRepository summaryRepository,
                            LearnTextbookRepository textbookRepository,
                            LearnProfileService profileService,
                            LearnUploadStore uploadStore,
                            LearnAnalysisService analysisService,
                            LearnRetrievalService retrievalService,
                            ModelGateway modelGateway,
                            LearnProperties properties,
                            ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.summaryRepository = summaryRepository;
        this.textbookRepository = textbookRepository;
        this.profileService = profileService;
        this.uploadStore = uploadStore;
        this.analysisService = analysisService;
        this.retrievalService = retrievalService;
        this.modelGateway = modelGateway;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    /** 服务重启后把卡在 ANALYZING 的任务置为 FAILED（否则前端会一直轮询）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverStaleTasks() {
        Instant cutoff = Instant.now().minus(properties.getStaleAnalysisAfter());
        int failed = taskRepository.failStaleAnalyzing(cutoff);
        if (failed > 0) {
            log.info("action=learn_stale_analysis_recovered count={}", failed);
        }
    }

    @Transactional
    public LearnTaskView create(CurrentActor actor, LearnTaskCreateRequest request) {
        profileService.requireChild(actor, request.childId());
        LearnGradeView grade = request.gradeId() != null
                ? profileService.findGrade(request.childId(), request.gradeId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST))
                : profileService.requireEffectiveGrade(actor, request.childId());
        String title = request.title() == null || request.title().isBlank()
                ? "作业 " + java.time.LocalDate.now()
                : request.title().strip();
        if (title.length() > 200) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Integer unitNo = request.unitNo();
        if (unitNo != null && (unitNo < 1 || unitNo > 99)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String unitLabel = request.unitLabel() == null ? "" : request.unitLabel().strip();
        if (unitNo != null) {
            unitLabel = "";
        } else if (unitLabel.length() > 32) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LocalDate examDate = request.examDate() == null ? LocalDate.now() : request.examDate();
        UUID id = UUID.randomUUID();
        taskRepository.insertTask(id, actor.subject(), request.childId(), grade.id(), unitNo, unitLabel,
                examDate, title, Instant.now());
        return detail(actor, id);
    }

    /** 教材根级单元选项（ADR-0050 §2）；教材未导入时返回空数组。 */
    @Transactional(readOnly = true)
    public List<LearnUnitView> units(CurrentActor actor, UUID gradeId) {
        LearnGradeView grade = profileService.requireGrade(actor, gradeId);
        return textbookRepository
                .findIdByKey(grade.subject(), grade.grade(), grade.publisher(), grade.edition())
                .map(textbookRepository::rootChapterTitles)
                .map(LearnUnitCatalog::options)
                .orElse(List.of());
    }

    /** 当前任务绑定教材的章节（ADR-0052 #68b）：标注表单只列本学科/出版社/版本对应章节。 */
    @Transactional(readOnly = true)
    public List<LearnChapterView> taskChapters(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        TaskScope scope = scopeFor(actor, task);
        if (scope.textbookId() == null) {
            return List.of();
        }
        return textbookRepository.chapters(scope.textbookId());
    }

    private record TaskScope(String subject, String grade, String publisher, String edition,
                             UUID textbookId, String unitPrefix) {
    }

    private TaskScope scopeFor(CurrentActor actor, LearnTaskRepository.TaskRow task) {
        LearnGradeView grade = task.gradeId() == null
                ? profileService.requireEffectiveGrade(actor, task.childId())
                : profileService.findGrade(task.childId(), task.gradeId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        UUID textbookId = textbookRepository
                .findIdByKey(grade.subject(), grade.grade(), grade.publisher(), grade.edition())
                .orElse(null);
        String unitPrefix = "";
        if (textbookId != null && task.unitNo() != null) {
            List<String> roots = textbookRepository.rootChapterTitles(textbookId);
            unitPrefix = LearnUnitCatalog.options(roots).stream()
                    .filter(unit -> unit.unitNo().equals(task.unitNo()))
                    .map(LearnUnitView::label)
                    .findFirst().orElse("");
        }
        return new TaskScope(grade.subject(), grade.grade(), grade.publisher(), grade.edition(),
                textbookId, unitPrefix);
    }

    @Transactional(readOnly = true)
    public LearnTaskView detail(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        List<LearnAnnotationView> annotations = taskRepository.findAnnotations(taskId);
        return new LearnTaskView(
                task.id(), task.childId(), task.gradeId(), task.title(), task.unitNo(),
                task.unitLabel(), task.examDate(), task.status(), task.progress(), task.imageCount(),
                task.errorMessage(),
                task.createdAt(), task.updatedAt(),
                taskRepository.findImages(taskId).stream()
                        .map(image -> new LearnImageView(image.id(), image.ordinal(), image.fileName(),
                                image.contentType(), image.byteSize()))
                        .toList(),
                annotations,
                summaryRepository.existsSummary(taskId),
                statsOf(annotations, taskRepository.summarizeDiagnostics(taskId)));
    }

    /** 识别统计（ADR-0053 #78）：按当前标注计算，随人工修改动态变化。 */
    static LearnTaskStatsView statsOf(List<LearnAnnotationView> annotations) {
        return statsOf(annotations, LearnTaskRepository.DiagnosticsSummary.EMPTY);
    }

    /**
     * 识别统计（ADR-0054 #78）：在标注统计之上加入 OCR 各阶段数量，
     * {@code missedRate} = 丢弃数 / (Ocr 题块数 + 丢弃数)，用于区分 OCR 丢块与后续环节丢弃。
     */
    static LearnTaskStatsView statsOf(List<LearnAnnotationView> annotations,
                                      LearnTaskRepository.DiagnosticsSummary diagnostics) {
        int total = annotations.size();
        int wrong = 0;
        int correct = 0;
        int autoWrong = 0;
        int manualWrong = 0;
        int falsePositive = 0;
        int modelCount = 0;
        double confidenceSum = 0;
        for (LearnAnnotationView annotation : annotations) {
            boolean isWrong = "WRONG".equals(annotation.status());
            boolean isCorrect = "CORRECT".equals(annotation.status());
            if (isWrong) {
                wrong++;
                if ("MODEL".equals(annotation.source())) {
                    autoWrong++;
                } else {
                    manualWrong++;
                }
            }
            if (isCorrect) {
                correct++;
                if ("MANUAL".equals(annotation.source())) {
                    falsePositive++;
                }
            }
            if ("MODEL".equals(annotation.source())) {
                modelCount++;
                confidenceSum += annotation.confidence();
            }
        }
        double markRate = wrong == 0 ? 0.0 : Math.round((double) autoWrong / wrong * 1000.0) / 1000.0;
        double falsePositiveRate = wrong == 0 ? 0.0
                : Math.round((double) falsePositive / wrong * 1000.0) / 1000.0;
        double avgConfidence = modelCount == 0 ? 0.0
                : Math.round(confidenceSum / modelCount * 1000.0) / 1000.0;
        LearnTaskRepository.DiagnosticsSummary diag = diagnostics == null
                ? LearnTaskRepository.DiagnosticsSummary.EMPTY : diagnostics;
        int dropped = diag.droppedCount();
        int groupTotal = diag.ocrGroupCount() + dropped;
        double missedRate = groupTotal == 0 ? 0.0
                : Math.round((double) dropped / groupTotal * 1000.0) / 1000.0;
        return new LearnTaskStatsView(total, wrong, correct, autoWrong, manualWrong,
                falsePositive, markRate, falsePositiveRate, avgConfidence,
                diag.markerCount(), diag.ocrBlockCount(), diag.ocrGroupCount(),
                diag.candidateCount(), dropped, missedRate);
    }

    @Transactional(readOnly = true)
    public LearnTaskPage list(CurrentActor actor, UUID childId, int page, int size) {
        if (page < 0 || size < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        int effectiveSize = Math.min(size, MAX_PAGE_SIZE);
        long total = taskRepository.countPage(actor.subject(), childId);
        List<LearnTaskSummaryView> items =
                taskRepository.findPage(actor.subject(), childId, effectiveSize, page * effectiveSize);
        return new LearnTaskPage(items, total, page, effectiveSize);
    }

    @Transactional
    public LearnImageView addImage(CurrentActor actor, UUID taskId, MultipartFile file) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (task.imageCount() >= properties.getMaxImagesPerTask()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String contentType = file.getContentType() == null
                ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!ALLOWED_TYPES.contains(contentType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (file.getSize() > properties.getMaxImageBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read upload", e);
        }
        int ordinal = taskRepository.findImages(taskId).size() + 1;
        UUID imageId = UUID.randomUUID();
        String relative = uploadStore.save(taskId, ordinal, contentType, bytes);
        taskRepository.insertImage(imageId, taskId, ordinal,
                safeFileName(file.getOriginalFilename()), contentType, bytes.length, relative, Instant.now());
        taskRepository.incrementImageCount(taskId, 1, Instant.now());
        // 图片变化后已有分析结果失效，需要重新分析
        taskRepository.updateState(taskId, LearnTaskStatus.PENDING.name(), 0, "", Instant.now());
        return new LearnImageView(imageId, ordinal, safeFileName(file.getOriginalFilename()),
                contentType, bytes.length);
    }

    /** 鉴权后返回图片文件：调用方负责把内容写回响应。 */
    @Transactional(readOnly = true)
    public ImageContent openImage(CurrentActor actor, UUID taskId, UUID imageId) {
        requireTask(actor, taskId);
        LearnTaskRepository.ImageRow image = taskRepository.findImage(taskId, imageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Path path;
        try {
            path = uploadStore.resolve(image.storagePath());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            return new ImageContent(java.nio.file.Files.readAllBytes(path), image.contentType(), image.fileName());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    public record ImageContent(byte[] bytes, String contentType, String fileName) {
    }

    @Transactional
    public void deleteImage(CurrentActor actor, UUID taskId, UUID imageId) {
        requireTask(actor, taskId);
        if (!taskRepository.deleteImage(taskId, imageId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        taskRepository.incrementImageCount(taskId, -1, Instant.now());
        taskRepository.updateState(taskId, LearnTaskStatus.PENDING.name(), 0, "", Instant.now());
    }

    @Transactional
    public void deleteTask(CurrentActor actor, UUID taskId) {
        requireTask(actor, taskId);
        taskRepository.deleteTask(taskId, actor.subject());
        uploadStore.deleteTask(taskId);
    }

    /** 触发异步分析，立即返回 ANALYZING；重复触发按幂等处理（已在分析中则直接返回）。 */
    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId) {
        return startAnalysis(actor, taskId, "", false, true);
    }

    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId, String modelId) {
        return startAnalysis(actor, taskId, modelId, false, true);
    }

    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId, String modelId, boolean useModel) {
        return startAnalysis(actor, taskId, modelId, useModel, true);
    }

    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId, String modelId,
                                       boolean useModel, boolean useRedInk) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            return detail(actor, taskId);
        }
        if (!LearnTaskStatus.canAnalyze(LearnTaskStatus.valueOf(task.status()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (task.imageCount() == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String effectiveModel = modelId == null ? "" : modelId.strip();
        validateModelForAnalysis(useModel, effectiveModel);
        TaskScope scope = scopeFor(actor, task);
        taskRepository.updateState(taskId, LearnTaskStatus.ANALYZING.name(), 1, "", Instant.now());
        String subject = scope.subject();
        String gradeName = scope.grade();
        UUID textbookId = scope.textbookId();
        String unitPrefix = scope.unitPrefix();
        boolean callModel = useModel;
        executor.submit(() -> analysisService.analyze(taskId, subject, gradeName, effectiveModel,
                callModel, useRedInk, textbookId, unitPrefix));
        return detail(actor, taskId);
    }

    /** 单张图片重新识别（ADR-0054 #76）：只清理/重建该图的 MODEL 标注，不影响其他图片与手工标注。 */
    @Transactional
    public LearnTaskView startImageAnalysis(CurrentActor actor, UUID taskId, UUID imageId,
                                            String modelId, boolean useModel, boolean useRedInk) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        requireImage(taskId, imageId);
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "task is analyzing");
        }
        String effectiveModel = modelId == null ? "" : modelId.strip();
        validateModelForAnalysis(useModel, effectiveModel);
        TaskScope scope = scopeFor(actor, task);
        taskRepository.updateState(taskId, LearnTaskStatus.ANALYZING.name(), 1, "", Instant.now());
        String subject = scope.subject();
        String gradeName = scope.grade();
        UUID textbookId = scope.textbookId();
        String unitPrefix = scope.unitPrefix();
        executor.submit(() -> analysisService.analyzeSingleImage(taskId, imageId, subject, gradeName,
                effectiveModel, useModel, useRedInk, textbookId, unitPrefix));
        return detail(actor, taskId);
    }

    private void validateModelForAnalysis(boolean useModel, String effectiveModel) {
        if (useModel && !effectiveModel.isEmpty()) {
            if (!modelGateway.isConfigured(effectiveModel)
                    || modelGateway.visionModelName(effectiveModel).isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }
    }

    /** 单图识别管线诊断（ADR-0054 #80）：OCR 原始文本、各阶段数量与坐标框。 */
    @Transactional(readOnly = true)
    public LearnImageDiagnosticsView imageDiagnostics(CurrentActor actor, UUID taskId, UUID imageId) {
        requireTask(actor, taskId);
        LearnTaskRepository.ImageDiagnosticsRow row = taskRepository
                .findImageDiagnostics(taskId, imageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return new LearnImageDiagnosticsView(
                row.imageId(), row.ordinal(), row.fileName(), row.pipelineNote(),
                row.markerCount(), row.ocrBlockCount(), row.droppedCount(), row.ocrGroupCount(),
                row.candidateCount(), row.redClusterCount(),
                parseDiagnosticsBoxes(row.ocrBlocksJson()),
                parseDiagnosticsBoxes(row.redClustersJson()),
                row.rawText());
    }

    private List<LearnImageDiagnosticsView.DiagnosticsBox> parseDiagnosticsBoxes(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json,
                    new TypeReference<List<LearnImageDiagnosticsView.DiagnosticsBox>>() { });
        } catch (Exception e) {
            log.warn("action=learn_diagnostics_parse_failed reason={}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    @Transactional
    public LearnAnnotationView addAnnotation(CurrentActor actor, UUID taskId,
                                             LearnAnnotationRequest request) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        UUID imageId = requireImage(taskId, request.imageId());
        double[] box = validatedBox(request.x(), request.y(), request.w(), request.h());
        String status = AnnotationStatuses.normalize(request.status(), AnnotationStatuses.WRONG);
        Assignment assignment = resolveAssignment(request.chapterId(), request.knowledgePointId());
        if (assignment.chapterId() == null
                && AnnotationStatuses.WRONG.equals(status)) {
            TaskScope scope = scopeFor(actor, task);
            String stem = normalizeStem(request.stem());
            String query = stem.isBlank() ? request.label().strip() : stem;
            Optional<LearnRetrievalCandidate> candidate = retrievalService.bestScoped(
                    query, scope.subject(), scope.grade(), scope.textbookId(), scope.unitPrefix());
            assignment = new Assignment(
                    candidate.map(LearnRetrievalCandidate::chapterId).orElse(null),
                    candidate.map(LearnRetrievalCandidate::knowledgePointId).orElse(null));
        }
        UUID id = UUID.randomUUID();
        taskRepository.insertAnnotation(id, taskId, imageId, box[0], box[1], box[2], box[3],
                truncate(request.label().strip(), 200), AnnotationErrorTypes.normalize(request.errorType()),
                QuestionTypes.normalize(request.questionType()), status,
                normalizeStem(request.stem()),
                assignment.chapterId(), assignment.knowledgePointId(), 1.0,
                AnnotationSource.MANUAL.name(), Instant.now());
        return taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("annotation vanished"));
    }

    @Transactional
    public LearnAnnotationView updateAnnotation(CurrentActor actor, UUID taskId, UUID annotationId,
                                                LearnAnnotationRequest request) {
        requireTask(actor, taskId);
        UUID imageId = requireImage(taskId, request.imageId());
        LearnAnnotationView existing = taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(annotationId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!existing.imageId().equals(imageId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        double[] box = validatedBox(request.x(), request.y(), request.w(), request.h());
        Assignment assignment = resolveAssignment(request.chapterId(), request.knowledgePointId());
        String status = AnnotationStatuses.normalize(request.status(), existing.status());
        boolean updated = taskRepository.updateAnnotation(taskId, annotationId, box[0], box[1], box[2], box[3],
                truncate(request.label().strip(), 200), AnnotationErrorTypes.normalize(request.errorType()),
                QuestionTypes.normalize(request.questionType()), status,
                normalizeStem(request.stem()),
                assignment.chapterId(), assignment.knowledgePointId(), Instant.now());
        if (!updated) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(annotationId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public void deleteAnnotation(CurrentActor actor, UUID taskId, UUID annotationId) {
        requireTask(actor, taskId);
        if (!taskRepository.deleteAnnotation(taskId, annotationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    public LearnTaskRepository.TaskRow requireTask(CurrentActor actor, UUID taskId) {
        return taskRepository.findTask(taskId, actor.subject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private UUID requireImage(UUID taskId, UUID imageId) {
        return taskRepository.findImage(taskId, imageId)
                .map(LearnTaskRepository.ImageRow::id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
    }

    private Assignment resolveAssignment(UUID chapterId, UUID knowledgePointId) {
        if (knowledgePointId != null) {
            UUID resolvedChapter = textbookRepository.chapterIdOfKnowledgePoint(knowledgePointId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
            if (chapterId != null && !chapterId.equals(resolvedChapter)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            return new Assignment(resolvedChapter, knowledgePointId);
        }
        if (chapterId != null && !textbookRepository.chapterExists(chapterId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new Assignment(chapterId, null);
    }

    private record Assignment(UUID chapterId, UUID knowledgePointId) {
    }

    private static double[] validatedBox(Double x, Double y, Double w, Double h) {
        if (x == null || y == null || w == null || h == null
                || x < 0 || y < 0 || w <= 0 || h <= 0 || x + w > 1.00001 || y + h > 1.00001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return new double[] { x, y, w, h };
    }

    /** 题干可为空（手工标注），给上限保护；换行压成空格便于检索。 */
    private static String normalizeStem(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return truncate(value.strip().replaceAll("\\s+", " "), 500);
    }

    private static String safeFileName(String name) {
        String value = name == null ? "image" : name.replaceAll("[\\r\\n\\\\/:*?\"<>|]", "_").strip();
        if (value.isEmpty()) {
            value = "image";
        }
        return value.length() <= 200 ? value : value.substring(0, 200);
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
