package com.triagedeck.learn.service;

import com.triagedeck.learn.api.LearnExamBlockAddRequest;
import com.triagedeck.learn.api.LearnExamBlockUpdateRequest;
import com.triagedeck.learn.api.LearnExamQuestionStatusRequest;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;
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
import com.triagedeck.learn.api.LearnBoxOverrideRequest;
import com.triagedeck.learn.api.LearnBoxRecognizeRequest;
import com.triagedeck.learn.api.LearnBoxRecognizeView;
import com.triagedeck.learn.api.LearnExamBlockHandwritingRequest;
import com.triagedeck.learn.api.LearnImageDiagnosticsView;
import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnGradeView;
import com.triagedeck.learn.api.LearnImageOrderRequest;
import com.triagedeck.learn.api.LearnImageView;
import com.triagedeck.learn.api.LearnRetrievalCandidate;
import com.triagedeck.learn.api.LearnTaskCreateRequest;
import com.triagedeck.learn.api.LearnTaskPage;
import com.triagedeck.learn.api.LearnTaskStatusView;
import com.triagedeck.learn.api.LearnTaskSummaryView;
import com.triagedeck.learn.api.LearnTaskUpdateRequest;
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
    private final LearnExamService examService;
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
                            LearnExamService examService,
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
        this.examService = examService;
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

    /** 修改任务信息（ADR-0056 #83 / ADR-0057 #93）：标题、年级、单元、做题日期。 */
    @Transactional
    public LearnTaskView update(CurrentActor actor, UUID taskId, LearnTaskUpdateRequest request) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        String title = task.title();
        if (request.title() != null) {
            String value = request.title().strip();
            if (value.isEmpty() || value.length() > 200) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            title = value;
        }
        boolean renameOnly = request.gradeId() == null && request.unitNo() == null
                && request.unitLabel() == null && request.examDate() == null;
        if (renameOnly) {
            taskRepository.updateTitle(taskId, actor.subject(), title, Instant.now());
            return detail(actor, taskId);
        }
        UUID gradeId = task.gradeId();
        if (request.gradeId() != null) {
            LearnGradeView grade = profileService.findGrade(task.childId(), request.gradeId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
            gradeId = grade.id();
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
        LocalDate examDate = request.examDate() == null ? task.examDate() : request.examDate();
        taskRepository.updateTaskMeta(taskId, gradeId, unitNo, unitLabel, examDate, title, Instant.now());
        boolean scopeChanged = !java.util.Objects.equals(task.gradeId(), gradeId)
                || !java.util.Objects.equals(task.unitNo(), unitNo)
                || !java.util.Objects.equals(task.unitLabel(), unitLabel);
        if (scopeChanged) {
            LearnTaskRepository.TaskRow updated = requireTask(actor, taskId);
            TaskScope updatedScope = scopeFor(actor, updated);
            int matched = reassociateAnnotations(taskId, updatedScope);
            log.info("action=learn_annotation_reassociated taskId={} matched={} reason=task-meta-updated",
                    taskId, matched);
        }
        return detail(actor, taskId);
    }

    /** 作业专用识别提示词（ADR-0117）：识别开始后不可再改；空串表示使用全局设置。 */
    @Transactional
    public LearnTaskView updateRecognizePrompt(CurrentActor actor, UUID taskId, String prompt) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (isRecognizedOrAnalyzing(task)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已识别，不能修改专用提示词");
        }
        String value = prompt == null ? "" : prompt.strip();
        if (value.length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        taskRepository.updateRecognizePrompt(taskId, actor.subject(), value, Instant.now());
        log.info("action=learn_task_prompt_updated taskId={} length={}", taskId, value.length());
        return detail(actor, taskId);
    }

    static boolean isRecognizedOrAnalyzing(LearnTaskRepository.TaskRow task) {
        return task.analysisCount() > 0
                || LearnTaskStatus.ANALYZING.name().equals(task.status())
                || LearnTaskStatus.ANALYZED.name().equals(task.status())
                || LearnTaskStatus.SUMMARIZED.name().equals(task.status());
    }

    /** 修改作业备注（ADR-0113）：仅记录文字，不影响任务状态与标注。 */
    @Transactional
    public LearnTaskView updateNote(CurrentActor actor, UUID taskId, String note) {
        String value = note == null ? "" : note.strip();
        if (value.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        taskRepository.updateNote(taskId, actor.subject(), value, Instant.now());
        return detail(actor, taskId);
    }

    /** 废弃/恢复任务（ADR-0061 #104）：只改标记，不删除图片与标注。 */
    @Transactional
    public LearnTaskView setDeprecated(CurrentActor actor, UUID taskId, boolean deprecated) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        taskRepository.setDeprecated(task.id(), actor.subject(), deprecated, Instant.now());
        log.info("action=learn_task_deprecated taskId={} deprecated={}", taskId, deprecated);
        return detail(actor, taskId);
    }

    /** 按当前任务教材/单元重新关联未挂章节的错题（ADR-0058 #95）。 */
    @Transactional
    public LearnTaskView reassociate(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        TaskScope scope = scopeFor(actor, task);
        int matched = reassociateAnnotations(taskId, scope);
        log.info("action=learn_annotation_reassociated taskId={} matched={} subject={} grade={} unitPrefix={}",
                taskId, matched, scope.subject(), scope.grade(), scope.unitPrefix());
        return detail(actor, taskId);
    }

    private int reassociateAnnotations(UUID taskId, TaskScope scope) {
        int matched = 0;
        Instant now = Instant.now();
        for (LearnAnnotationView annotation : taskRepository.findAnnotations(taskId)) {
            if (annotation.chapterId() != null) {
                continue;
            }
            UUID chapterId = null;
            UUID knowledgePointId = null;
            if (AnnotationStatuses.WRONG.equals(annotation.status())) {
                Optional<LearnRetrievalCandidate> candidate = retrievalService.locate(
                        annotation.label(), annotation.stem(), scope.subject(), scope.grade(),
                        scope.textbookId(), scope.unitPrefix());
                if (candidate.isPresent()) {
                    chapterId = candidate.get().chapterId();
                    knowledgePointId = candidate.get().knowledgePointId();
                }
            }
            if (chapterId == null) {
                chapterId = scope.unitChapterId();
            }
            if (chapterId == null) {
                continue;
            }
            if (taskRepository.updateAnnotationAssociation(taskId, annotation.id(), chapterId,
                    knowledgePointId, now)) {
                matched++;
            }
        }
        return matched;
    }

    /** 复制任务（ADR-0056 #87）：只复制创建信息与图片，不复制标注和总结。 */
    @Transactional
    public LearnTaskView copy(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow source = requireTask(actor, taskId);
        String base = source.title() == null ? "" : source.title().strip();
        if (base.length() > 196) {
            base = base.substring(0, 196);
        }
        String title = base + "（副本）";
        UUID newId = UUID.randomUUID();
        Instant now = Instant.now();
        taskRepository.insertTask(newId, actor.subject(), source.childId(), source.gradeId(),
                source.unitNo(), source.unitLabel(), source.examDate(), title, now);
        if (source.recognizePromptExtra() != null && !source.recognizePromptExtra().isBlank()) {
            taskRepository.updateRecognizePrompt(newId, actor.subject(),
                    source.recognizePromptExtra(), now);
        }
        int copied = 0;
        for (LearnTaskRepository.ImageRow image : taskRepository.findImages(taskId)) {
            byte[] bytes;
            try {
                bytes = java.nio.file.Files.readAllBytes(uploadStore.resolve(image.storagePath()));
            } catch (IOException | RuntimeException e) {
                log.warn("action=learn_task_copy_image_skipped taskId={} imageId={}", taskId, image.id());
                continue;
            }
            String relative = uploadStore.save(newId, image.ordinal(), image.contentType(), bytes);
            UUID newImageId = UUID.randomUUID();
            taskRepository.insertImage(newImageId, newId, image.ordinal(), image.fileName(),
                    image.contentType(), bytes.length, relative, now);
            examService.copyImageAssetsAndDocument(taskId, image.id(), newId, newImageId,
                    image.ordinal(), image.fileName());
            copied++;
        }
        if (copied > 0) {
            taskRepository.incrementImageCount(newId, copied, now);
        }
        log.info("action=learn_task_copied sourceTaskId={} newTaskId={} images={}", taskId, newId, copied);
        return detail(actor, newId);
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
        return textbookRepository.chaptersLite(scope.textbookId());
    }

    record TaskScope(String subject, String grade, String publisher, String edition,
                     UUID textbookId, String unitPrefix, UUID unitChapterId) {
    }

    private Optional<LearnGradeView> resolveTaskGrade(LearnTaskRepository.TaskRow task) {
        if (task.gradeId() != null) {
            return profileService.findGrade(task.childId(), task.gradeId());
        }
        return profileService.findEffectiveGrade(task.childId());
    }

    TaskScope scopeFor(CurrentActor actor, LearnTaskRepository.TaskRow task) {
        LearnGradeView grade = task.gradeId() == null
                ? profileService.requireEffectiveGrade(actor, task.childId())
                : profileService.findGrade(task.childId(), task.gradeId())
                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        UUID textbookId = textbookRepository
                .findIdByKey(grade.subject(), grade.grade(), grade.publisher(), grade.edition())
                .orElse(null);
        String unitPrefix = "";
        UUID unitChapterId = null;
        if (textbookId != null && task.unitNo() != null) {
            List<String> roots = textbookRepository.rootChapterTitles(textbookId);
            unitPrefix = LearnUnitCatalog.options(roots).stream()
                    .filter(unit -> unit.unitNo().equals(task.unitNo()))
                    .map(LearnUnitView::label)
                    .findFirst().orElse("");
            if (!unitPrefix.isBlank()) {
                unitChapterId = textbookRepository
                        .findRootChapterIdByPrefix(textbookId, unitPrefix)
                        .orElse(null);
            }
        }
        return new TaskScope(grade.subject(), grade.grade(), grade.publisher(), grade.edition(),
                textbookId, unitPrefix, unitChapterId);
    }

    /** 前端识别轮询用轻量状态：只查任务头，不加载图片/标注（ADR-0107）。 */
    @Transactional(readOnly = true)
    public LearnTaskStatusView taskStatus(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        return new LearnTaskStatusView(task.id(), task.status(), task.progress(),
                task.errorMessage(), task.updatedAt());
    }

    @Transactional(readOnly = true)
    public LearnTaskView detail(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        List<LearnAnnotationView> annotations = withQuestionText(taskId, taskRepository.findAnnotations(taskId));
        boolean hasSummary = summaryRepository.existsSummary(taskId);
        Optional<LearnGradeView> gradeInfo = resolveTaskGrade(task);
        List<LearnTaskRepository.ImageRow> imageRows = taskRepository.findImages(taskId);
        boolean canAnalyzeNow = canAnalyze(task)
                && imageRows.stream().noneMatch(image -> image.analyzedAt() != null);
        return new LearnTaskView(
                task.id(), task.childId(), task.gradeId(),
                gradeInfo.map(LearnGradeView::grade).orElse(""),
                gradeInfo.map(LearnGradeView::subject).orElse(""),
                gradeInfo.map(LearnGradeView::publisher).orElse(""),
                gradeInfo.map(LearnGradeView::edition).orElse(""),
                task.title(), task.unitNo(),
                task.unitLabel(), task.examDate(), task.status(), task.progress(), task.imageCount(),
                task.analysisCount(), canAnalyzeNow, task.deprecated(),
                task.errorMessage(),
                task.note(),
                task.recognizePromptExtra(),
                task.recognizePromptUsed(),
                task.createdAt(), task.updatedAt(),
                imageRows.stream()
                        .map(image -> new LearnImageView(image.id(), image.ordinal(), image.fileName(),
                                image.contentType(), image.byteSize(), image.analyzedAt() != null))
                        .toList(),
                annotations,
                hasSummary,
                statsOf(annotations));
    }

    /**
     * 旧标注（V15 之前）的 question_text 为空：按该图已存 OCR 块重新分组，取与标注框重叠最多的
     * 题块原文回推完整题目（ADR-0062 #106），失败回退 stem/label。
     */
    private List<LearnAnnotationView> withQuestionText(UUID taskId, List<LearnAnnotationView> annotations) {
        boolean needsFallback = annotations.stream()
                .anyMatch(a -> a.questionText() == null || a.questionText().isBlank());
        if (!needsFallback) {
            return annotations;
        }
        Map<UUID, List<QuestionBlockGrouper.Block>> blocksByImage = new HashMap<>();
        List<LearnAnnotationView> result = new ArrayList<>(annotations.size());
        for (LearnAnnotationView a : annotations) {
            String text = a.questionText();
            if (text == null || text.isBlank()) {
                List<QuestionBlockGrouper.Block> blocks = blocksByImage.computeIfAbsent(
                        a.imageId(), imageId -> loadOcrBlocks(taskId, imageId));
                text = bestBlockText(blocks, a.x(), a.y(), a.w(), a.h());
                if (text.isBlank()) {
                    text = a.stem() == null ? "" : a.stem();
                }
                if (text.isBlank()) {
                    text = a.label() == null ? "" : a.label();
                }
            }
            if (text.equals(a.questionText())) {
                result.add(a);
                continue;
            }
            result.add(new LearnAnnotationView(a.id(), a.imageId(), a.x(), a.y(), a.w(), a.h(),
                    a.label(), a.errorType(), a.questionType(), a.status(), a.stem(),
                    a.chapterId(), a.chapterPath(), a.knowledgePointId(), a.knowledgePointName(),
                    a.confidence(), a.source(), a.autoStatus(), text,
                    a.editedQuestionText(), a.activeVersion(), a.mergedInto(), a.sortOrder(),
                    a.boxEdited()));
        }
        return result;
    }

    private List<QuestionBlockGrouper.Block> loadOcrBlocks(UUID taskId, UUID imageId) {
        return taskRepository.findImageDiagnostics(taskId, imageId)
                .map(row -> {
                    String json = row.ocrBlocksJson();
                    if (json == null || json.isBlank()) {
                        return List.<QuestionBlockGrouper.Block>of();
                    }
                    try {
                        List<LearnImageDiagnosticsView.DiagnosticsBox> boxes = objectMapper.readValue(
                                json, new TypeReference<List<LearnImageDiagnosticsView.DiagnosticsBox>>() { });
                        List<OcrMarkupParser.Block> raw = new ArrayList<>(boxes.size());
                        for (LearnImageDiagnosticsView.DiagnosticsBox box : boxes) {
                            raw.add(new OcrMarkupParser.Block(box.text() == null ? "" : box.text(),
                                    box.x(), box.y(), box.w(), box.h(),
                                    box.type() == null || box.type().isBlank() ? "text" : box.type()));
                        }
                        return QuestionBlockGrouper.group(raw);
                    } catch (Exception e) {
                        log.warn("action=learn_question_text_parse_failed imageId={} reason={}",
                                imageId, e.getClass().getSimpleName());
                        return List.<QuestionBlockGrouper.Block>of();
                    }
                })
                .orElse(List.of());
    }

    private static String bestBlockText(List<QuestionBlockGrouper.Block> blocks,
                                        double x, double y, double w, double h) {
        if (blocks.isEmpty()) {
            return "";
        }
        String best = "";
        double bestOverlap = 0;
        for (QuestionBlockGrouper.Block block : blocks) {
            double left = Math.max(x, block.x());
            double top = Math.max(y, block.y());
            double right = Math.min(x + w, block.x() + block.w());
            double bottom = Math.min(y + h, block.y() + block.h());
            double overlap = Math.max(0, right - left) * Math.max(0, bottom - top);
            if (overlap > bestOverlap && block.text() != null && !block.text().isBlank()) {
                bestOverlap = overlap;
                best = block.text();
            }
        }
        return best;
    }

    /**
     * 识别统计（ADR-0056 #90）：按最终人工结果作为真值，autoStatus 记录模型原始判定。
     * TP = 自动判错且最终仍 WRONG；FN = 最终 WRONG 但不是自动判错；FP = 自动判错但最终非 WRONG；
     * Total = TP + FN；Recall = TP/(TP+FN)；Precision = TP/(TP+FP)；Accuracy = TP/Total。
     */
    static LearnTaskStatsView statsOf(List<LearnAnnotationView> annotations) {
        int tp = 0;
        int fn = 0;
        int fp = 0;
        for (LearnAnnotationView annotation : annotations) {
            if (annotation.mergedInto() != null) {
                continue;
            }
            boolean finalWrong = "WRONG".equals(annotation.status());
            boolean autoWrong = "WRONG".equals(annotation.autoStatus());
            if (autoWrong && finalWrong) {
                tp++;
            } else if (!autoWrong && finalWrong) {
                fn++;
            } else if (autoWrong && !finalWrong) {
                fp++;
            }
        }
        int total = tp + fn;
        double recall = total == 0 ? 0.0 : round3((double) tp / total);
        double precision = tp + fp == 0 ? 0.0 : round3((double) tp / (tp + fp));
        double accuracy = total == 0 ? 0.0 : round3((double) tp / total);
        return new LearnTaskStatsView(tp, fn, fp, total, recall, precision, accuracy);
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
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
        requireEditable(task);
        if (task.imageCount() >= properties.getMaxImagesPerTask()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "每个作业最多上传 " + properties.getMaxImagesPerTask() + " 张图片");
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
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "task is analyzing");
        }
        int ordinal = taskRepository.findImages(taskId).size() + 1;
        UUID imageId = UUID.randomUUID();
        String relative = uploadStore.save(taskId, ordinal, contentType, bytes);
        taskRepository.insertImage(imageId, taskId, ordinal,
                safeFileName(file.getOriginalFilename()), contentType, bytes.length, relative, Instant.now());
        taskRepository.incrementImageCount(taskId, 1, Instant.now());
        // 已有分析结果时追加图片保留旧标注与旧状态，新页单独识别（ADR-0056 #86）
        boolean hasAnalysis = task.analysisCount() > 0
                || LearnTaskStatus.ANALYZED.name().equals(task.status())
                || LearnTaskStatus.SUMMARIZED.name().equals(task.status());
        if (!hasAnalysis) {
            taskRepository.updateState(taskId, LearnTaskStatus.PENDING.name(), 0, "", Instant.now());
        }
        return new LearnImageView(imageId, ordinal, safeFileName(file.getOriginalFilename()),
                contentType, bytes.length, false);
    }

    /** 结构化试卷文档（ADR-0082 / 任务 159）：旧任务没有文档时尝试从诊断块回建。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument examDocument(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        com.triagedeck.learn.api.ExamDocument document = examService.loadDocument(taskId);
        if (document.pages() != null && !document.pages().isEmpty()) {
            return enrichDocument(taskId, document);
        }
        boolean backfilled = false;
        for (LearnTaskRepository.ImageRow image : taskRepository.findImages(taskId)) {
            List<OcrMarkupParser.Block> blocks = parseStoredBlocks(taskId, image.id());
            if (blocks.isEmpty()) {
                continue;
            }
            examService.backfillDocument(taskId, image.id(), image.ordinal(), image.fileName(), blocks);
            backfilled = true;
        }
        return enrichDocument(taskId, backfilled ? examService.loadDocument(taskId) : document);
    }

    /** 全题集移除/恢复题目或块（ADR-0085）：只影响展示与打印，不删除原始试卷内容。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument setExamDocumentRemoved(CurrentActor actor, UUID taskId,
                                                                        UUID targetId, boolean removed) {
        requireTask(actor, taskId);
        try {
            return enrichDocument(taskId, examService.setRemoved(taskId, targetId, removed));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 编辑结构化试卷内容块（文字/图片并排/移动/还原，ADR-0089）。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument updateExamDocumentBlock(CurrentActor actor, UUID taskId,
                                                                         UUID blockId,
                                                                         LearnExamBlockUpdateRequest request) {
        requireTask(actor, taskId);
        try {
            return enrichDocument(taskId, examService.updateBlock(taskId, blockId, request.text(),
                    request.inline(), request.move(), request.restore()));
        } catch (IllegalArgumentException e) {
            if ("invalid move direction".equals(e.getMessage())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 向结构化试卷大题/小题追加文字块（ADR-0089）。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument addExamDocumentBlock(CurrentActor actor, UUID taskId,
                                                                      LearnExamBlockAddRequest request) {
        requireTask(actor, taskId);
        try {
            return enrichDocument(taskId, examService.addBlock(taskId, request.containerId(),
                    request.afterBlockId(), request.text()));
        } catch (IllegalArgumentException e) {
            if ("text is required".equals(e.getMessage())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 人工改判小题错题状态（ADR-0091）。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument setExamQuestionStatus(CurrentActor actor, UUID taskId,
                                                                       LearnExamQuestionStatusRequest request) {
        requireTask(actor, taskId);
        try {
            return enrichDocument(taskId, examService.setQuestionStatus(taskId,
                    request.questionId(), request.status()));
        } catch (IllegalArgumentException e) {
            if ("invalid question status".equals(e.getMessage())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 去手写单块保留原文/重新清洗（ADR-0095）。 */
    @Transactional
    public com.triagedeck.learn.api.ExamDocument setExamBlockHandwriting(CurrentActor actor, UUID taskId,
                                                                         LearnExamBlockHandwritingRequest request) {
        requireTask(actor, taskId);
        try {
            return enrichDocument(taskId, examService.setHandwritingRestored(taskId,
                    request.blockId(), Boolean.TRUE.equals(request.restore())));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 把标注的错题判定与人工覆盖层合入结构化试卷（只派生，不写回原文）。 */
    private com.triagedeck.learn.api.ExamDocument enrichDocument(UUID taskId,
                                                                 com.triagedeck.learn.api.ExamDocument doc) {
        return examService.applyQuestionStatuses(doc, taskRepository.findAnnotations(taskId));
    }

    private List<OcrMarkupParser.Block> parseStoredBlocks(UUID taskId, UUID imageId) {
        return taskRepository.findImageDiagnostics(taskId, imageId)
                .map(row -> {
                    String json = row.ocrBlocksJson();
                    if (json == null || json.isBlank()) {
                        return List.<OcrMarkupParser.Block>of();
                    }
                    try {
                        List<LearnImageDiagnosticsView.DiagnosticsBox> boxes = objectMapper.readValue(
                                json, new TypeReference<List<LearnImageDiagnosticsView.DiagnosticsBox>>() { });
                        List<OcrMarkupParser.Block> result = new ArrayList<>(boxes.size());
                        for (LearnImageDiagnosticsView.DiagnosticsBox box : boxes) {
                            result.add(new OcrMarkupParser.Block(
                                    box.text() == null ? "" : box.text(),
                                    box.x(), box.y(), box.w(), box.h(),
                                    box.type() == null || box.type().isBlank() ? "text" : box.type()));
                        }
                        return result;
                    } catch (Exception e) {
                        log.warn("action=learn_diagnostics_block_parse_failed imageId={} reason={}",
                                imageId, e.getClass().getSimpleName());
                        return List.<OcrMarkupParser.Block>of();
                    }
                })
                .orElse(List.of());
    }

    /** 读取 OCR 图片裁剪资产（ADR-0082 / 任务 159）。 */
    @Transactional(readOnly = true)
    public ImageContent examAsset(CurrentActor actor, UUID taskId, UUID assetId) {
        requireTask(actor, taskId);
        try {
            LearnExamService.AssetContent asset = examService.openAsset(taskId, assetId);
            return new ImageContent(asset.bytes(), asset.contentType(), asset.fileName(), null);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 鉴权后返回图片文件：调用方负责把内容写回响应。 */
    @Transactional(readOnly = true)
    public ImageContent openImage(CurrentActor actor, UUID taskId, UUID imageId) {
        return openImage(actor, taskId, imageId, "original");
    }

    /**
     * 图片读取（ADR-0056 #88）：variant=preview 返回最大边 1600 的 JPEG 预览并磁盘缓存；
     * original 仍返回原图。响应带 ETag 供浏览器缓存与 304 协商。
     */
    @Transactional(readOnly = true)
    public ImageContent openImage(CurrentActor actor, UUID taskId, UUID imageId, String variant) {
        requireTask(actor, taskId);
        LearnTaskRepository.ImageRow image = taskRepository.findImage(taskId, imageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean preview = "preview".equalsIgnoreCase(variant);
        Path path;
        try {
            path = uploadStore.resolve(image.storagePath());
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        try {
            if (preview) {
                Path previewPath = uploadStore.previewPath(taskId, imageId);
                if (java.nio.file.Files.isRegularFile(previewPath)) {
                    byte[] cached = java.nio.file.Files.readAllBytes(previewPath);
                    return new ImageContent(cached, "image/jpeg", image.fileName(),
                            etagOf(image, "preview", cached.length));
                }
                byte[] original = java.nio.file.Files.readAllBytes(path);
                byte[] resized = previewBytes(original, image.contentType());
                uploadStore.savePreview(taskId, imageId, resized);
                return new ImageContent(resized, "image/jpeg", image.fileName(),
                        etagOf(image, "preview", resized.length));
            }
            byte[] bytes = java.nio.file.Files.readAllBytes(path);
            return new ImageContent(bytes, image.contentType(), image.fileName(),
                    etagOf(image, "original", bytes.length));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static String etagOf(LearnTaskRepository.ImageRow image, String variant, int length) {
        return "\"" + image.id() + "-" + variant + "-" + image.byteSize() + "-" + length + "\"";
    }

    private static byte[] previewBytes(byte[] original, String contentType) {
        try {
            LearnImagePreprocessor preprocessor = new LearnImagePreprocessor(new LearnProperties());
            byte[] prepared = preprocessor.prepare(original, contentType);
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(prepared));
            if (source == null) {
                return prepared;
            }
            int longest = Math.max(source.getWidth(), source.getHeight());
            BufferedImage target = source;
            if (longest > 1600) {
                double ratio = 1600.0 / longest;
                int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
                int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
                target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = target.createGraphics();
                try {
                    graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                            RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    graphics.setRenderingHint(RenderingHints.KEY_RENDERING,
                            RenderingHints.VALUE_RENDER_QUALITY);
                    graphics.drawImage(source, 0, 0, width, height, null);
                } finally {
                    graphics.dispose();
                }
            } else if (target.getType() != BufferedImage.TYPE_INT_RGB) {
                BufferedImage rgb = new BufferedImage(target.getWidth(), target.getHeight(),
                        BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = rgb.createGraphics();
                try {
                    graphics.drawImage(target, 0, 0, null);
                } finally {
                    graphics.dispose();
                }
                target = rgb;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(target, "jpg", out)) {
                return prepared;
            }
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            return original;
        }
    }

    public record ImageContent(byte[] bytes, String contentType, String fileName, String etag) {
    }

    /**
     * 删除图片（ADR-0115）：未总结前允许；已识别任务删除图片时一并清理该页的标注（错题/全题）
     * 与试卷内容（外键级联 + 配图资产清理）。剩余图片重排为 1..n，避免页序空洞与后续上传撞号。
     */
    @Transactional
    public void deleteImage(CurrentActor actor, UUID taskId, UUID imageId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        requireEditable(task);
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "task is analyzing");
        }
        if (!taskRepository.deleteImage(taskId, imageId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        examService.deleteImageAssets(taskId, imageId);
        Instant now = Instant.now();
        taskRepository.incrementImageCount(taskId, -1, now);
        List<LearnTaskRepository.ImageRow> remaining = taskRepository.findImages(taskId);
        int offset = 100000 + remaining.size();
        for (int i = 0; i < remaining.size(); i++) {
            taskRepository.updateImageOrdinal(taskId, remaining.get(i).id(), offset + i);
        }
        for (int i = 0; i < remaining.size(); i++) {
            taskRepository.updateImageOrdinal(taskId, remaining.get(i).id(), i + 1);
        }
        boolean keepAnalyzed = LearnTaskStatus.ANALYZED.name().equals(task.status())
                && !remaining.isEmpty();
        if (keepAnalyzed) {
            taskRepository.updateState(taskId, LearnTaskStatus.ANALYZED.name(), 100,
                    task.errorMessage(), now);
        } else {
            taskRepository.updateState(taskId, LearnTaskStatus.PENDING.name(), 0, "", now);
        }
        log.info("action=learn_image_deleted taskId={} imageId={} remaining={} status={}",
                taskId, imageId, remaining.size(),
                keepAnalyzed ? LearnTaskStatus.ANALYZED.name() : LearnTaskStatus.PENDING.name());
    }

    /** 彻底删除前必须已废弃（ADR-0064 #108）；未废弃时前端不显示删除入口，后端同样拦截。 */
    static boolean canPurge(LearnTaskRepository.TaskRow task) {
        return task.deprecated();
    }

    @Transactional
    public void deleteTask(CurrentActor actor, UUID taskId) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (!canPurge(task)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "请先废弃任务，再彻底删除");
        }
        taskRepository.deleteTask(taskId, actor.subject());
        uploadStore.deleteTask(taskId);
        log.info("action=learn_task_purged taskId={}", taskId);
    }

    /** 触发异步分析，立即返回 ANALYZING；重复触发按幂等处理（已在分析中则直接返回）。 */
    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId) {
        return startAnalysis(actor, taskId, "", "");
    }

    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId, String modelId) {
        return startAnalysis(actor, taskId, modelId, "");
    }

    /**
     * 整任务识别（ADR-0069 #119/#122）：只能识别一次；始终调用已配置模型（未配置时保留 OCR 题块）。
     * purpose 可切换 rich_layout_recognition / text_recognition 用于对比。
     */
    @Transactional
    public LearnTaskView startAnalysis(CurrentActor actor, UUID taskId, String modelId, String purpose) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            return detail(actor, taskId);
        }
        boolean analyzable = LearnTaskStatus.canAnalyze(LearnTaskStatus.valueOf(task.status()))
                || LearnTaskStatus.SUMMARIZED.name().equals(task.status());
        if (!analyzable) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (task.imageCount() == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (task.analysisCount() >= 1 && !LearnTaskStatus.FAILED.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "识别只能进行一次");
        }
        boolean anyImageAnalyzed = taskRepository.findImages(taskId).stream()
                .anyMatch(image -> image.analyzedAt() != null);
        if (anyImageAnalyzed) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已有页面识别过，不可再次识别");
        }
        String effectiveModel = modelId == null ? "" : modelId.strip();
        validateModelForAnalysis(effectiveModel);
        String effectivePurpose = normalizePurpose(purpose);
        TaskScope scope = scopeFor(actor, task);
        Instant now = Instant.now();
        taskRepository.incrementAnalysisCount(taskId, now);
        taskRepository.updateState(taskId, LearnTaskStatus.ANALYZING.name(), 1, "", now);
        taskRepository.updateRecognizePromptUsed(taskId,
                analysisService.effectivePromptFor(task.recognizePromptExtra()), now);
        String subject = scope.subject();
        String gradeName = scope.grade();
        UUID textbookId = scope.textbookId();
        String unitPrefix = scope.unitPrefix();
        UUID unitChapterId = scope.unitChapterId();
        executor.submit(() -> analysisService.analyze(taskId, subject, gradeName, effectiveModel,
                effectivePurpose, textbookId, unitPrefix, unitChapterId));
        return detail(actor, taskId);
    }

    /** 单张图片识别（每页只能一次，ADR-0069 #122）：只清理/重建该图的 MODEL 标注，不影响其他图片与手工标注。 */
    @Transactional
    public LearnTaskView startImageAnalysis(CurrentActor actor, UUID taskId, UUID imageId,
                                            String modelId, String purpose) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        requireEditable(task);
        LearnTaskRepository.ImageRow image = taskRepository.findImage(taskId, imageId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "task is analyzing");
        }
        if (image.analyzedAt() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "image already analyzed");
        }
        String effectiveModel = modelId == null ? "" : modelId.strip();
        validateModelForAnalysis(effectiveModel);
        String effectivePurpose = normalizePurpose(purpose);
        TaskScope scope = scopeFor(actor, task);
        Instant now = Instant.now();
        taskRepository.updateState(taskId, LearnTaskStatus.ANALYZING.name(), 1, "", now);
        taskRepository.updateRecognizePromptUsed(taskId,
                analysisService.effectivePromptFor(task.recognizePromptExtra()), now);
        String subject = scope.subject();
        String gradeName = scope.grade();
        UUID textbookId = scope.textbookId();
        String unitPrefix = scope.unitPrefix();
        UUID unitChapterId = scope.unitChapterId();
        executor.submit(() -> analysisService.analyzeSingleImage(taskId, imageId, subject, gradeName,
                effectiveModel, effectivePurpose, textbookId, unitPrefix, unitChapterId));
        return detail(actor, taskId);
    }

    static boolean canAnalyze(LearnTaskRepository.TaskRow task) {
        if (LearnTaskStatus.ANALYZING.name().equals(task.status())) {
            return false;
        }
        if (LearnTaskStatus.FAILED.name().equals(task.status())) {
            return true;
        }
        return task.analysisCount() == 0 && LearnTaskStatus.PENDING.name().equals(task.status());
    }

    private void validateModelForAnalysis(String effectiveModel) {
        if (!effectiveModel.isEmpty()) {
            if (!modelGateway.isConfigured(effectiveModel)
                    || modelGateway.visionModelName(effectiveModel).isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
        }
    }

    private String normalizePurpose(String purpose) {
        if (purpose == null || purpose.isBlank()) {
            String configured = properties.getOcr().getPurpose();
            return LearnAnalysisService.PURPOSE_TEXT.equals(configured)
                    ? LearnAnalysisService.PURPOSE_TEXT : LearnAnalysisService.PURPOSE_RICH;
        }
        String value = purpose.strip();
        if (!LearnAnalysisService.PURPOSE_RICH.equals(value)
                && !LearnAnalysisService.PURPOSE_TEXT.equals(value)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return value;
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
                row.candidateCount(),
                parseDiagnosticsBoxes(row.ocrBlocksJson()),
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
        requireEditable(task);
        UUID imageId = requireImage(taskId, request.imageId());
        double[] box = validatedBox(request.x(), request.y(), request.w(), request.h());
        String status = AnnotationStatuses.normalize(request.status(), AnnotationStatuses.WRONG);
        Assignment assignment = resolveAssignment(request.chapterId(), request.knowledgePointId());
        if (assignment.chapterId() == null) {
            TaskScope scope = scopeFor(actor, task);
            if (AnnotationStatuses.WRONG.equals(status)) {
                String stem0 = normalizeStem(request.stem());
                Optional<LearnRetrievalCandidate> candidate = retrievalService.locate(
                        request.label().strip(), stem0, scope.subject(), scope.grade(),
                        scope.textbookId(), scope.unitPrefix());
                assignment = new Assignment(
                        candidate.map(LearnRetrievalCandidate::chapterId).orElse(null),
                        candidate.map(LearnRetrievalCandidate::knowledgePointId).orElse(null));
            }
            assignment = withUnitFallback(assignment, scope);
        }
        UUID id = UUID.randomUUID();
        String stem = normalizeStem(request.stem());
        String questionText = stem.isBlank()
                ? truncate(request.label().strip(), 4000) : stem;
        taskRepository.insertAnnotation(id, taskId, imageId, box[0], box[1], box[2], box[3],
                truncate(request.label().strip(), 200), AnnotationErrorTypes.normalize(request.errorType()),
                QuestionTypes.normalize(request.questionType()), status,
                stem, questionText,
                assignment.chapterId(), assignment.knowledgePointId(), 1.0,
                AnnotationSource.MANUAL.name(), null, Instant.now());
        return taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalStateException("annotation vanished"));
    }

    @Transactional
    public LearnAnnotationView updateAnnotation(CurrentActor actor, UUID taskId, UUID annotationId,
                                                LearnAnnotationRequest request) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        requireEditable(task);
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
        if (assignment.chapterId() == null) {
            TaskScope scope = scopeFor(actor, task);
            if (AnnotationStatuses.WRONG.equals(status)) {
                String normalizedStem = normalizeStem(request.stem());
                Optional<LearnRetrievalCandidate> candidate = retrievalService.locate(
                        request.label().strip(), normalizedStem, scope.subject(), scope.grade(),
                        scope.textbookId(), scope.unitPrefix());
                assignment = new Assignment(
                        candidate.map(LearnRetrievalCandidate::chapterId).orElse(null),
                        candidate.map(LearnRetrievalCandidate::knowledgePointId).orElse(null));
            }
            assignment = withUnitFallback(assignment, scope);
        }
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

    /**
     * 单框重新识别（ADR-0078 #149）：按当前（或未保存的）框裁剪后只用 OCR 识别题目全文，
     * 写入修改版本并保留原始版本；识别不到时抛 400 由用户手动修改。
     */
    public LearnAnnotationView recognizeBox(CurrentActor actor, UUID taskId, UUID annotationId,
                                            LearnBoxOverrideRequest override, String purpose) {
        requireEditable(requireTask(actor, taskId));
        LearnAnnotationView existing = requireAnnotation(taskId, annotationId);
        double[] box = override != null && override.x() != null && override.y() != null
                && override.w() != null && override.h() != null
                ? validatedBox(override.x(), override.y(), override.w(), override.h())
                : new double[] { existing.x(), existing.y(), existing.w(), existing.h() };
        List<LearnAnalysisService.BoxRecognition> results = analysisService.recognizeBoxes(
                taskId,
                List.of(new LearnAnalysisService.BoxTarget(annotationId, existing.imageId(),
                        box[0], box[1], box[2], box[3])),
                normalizePurpose(purpose));
        LearnAnalysisService.BoxRecognition result = results.get(0);
        if (!result.success()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, result.message());
        }
        taskRepository.updateAnnotationRecognizedText(taskId, annotationId, result.text(), Instant.now());
        return requireAnnotation(taskId, annotationId);
    }

    /** 批量重新识别（ADR-0078 #149）：多个框拼成一张图一次 OCR，失败项保持原文本。 */
    public LearnBoxRecognizeView recognizeBoxes(CurrentActor actor, UUID taskId,
                                                LearnBoxRecognizeRequest request, String purpose) {
        requireEditable(requireTask(actor, taskId));
        List<LearnAnnotationView> annotations = taskRepository.findAnnotations(taskId);
        Map<UUID, LearnAnnotationView> byId = new HashMap<>();
        for (LearnAnnotationView annotation : annotations) {
            byId.put(annotation.id(), annotation);
        }
        Map<UUID, double[]> overrides = new HashMap<>();
        if (request.boxes() != null) {
            for (LearnBoxRecognizeRequest.Box box : request.boxes()) {
                overrides.put(box.annotationId(),
                        validatedBox(box.x(), box.y(), box.w(), box.h()));
            }
        }
        List<UUID> ids = request.annotationIds().stream().distinct().toList();
        Map<UUID, LearnBoxRecognizeView.Item> items = new HashMap<>();
        List<LearnAnalysisService.BoxTarget> targets = new ArrayList<>();
        for (UUID id : ids) {
            LearnAnnotationView annotation = byId.get(id);
            if (annotation == null) {
                items.put(id, new LearnBoxRecognizeView.Item(id, false, "", "未找到该题目"));
                continue;
            }
            double[] box = overrides.get(id);
            if (box == null) {
                box = new double[] { annotation.x(), annotation.y(), annotation.w(), annotation.h() };
            }
            targets.add(new LearnAnalysisService.BoxTarget(id, annotation.imageId(),
                    box[0], box[1], box[2], box[3]));
        }
        List<LearnAnalysisService.BoxRecognition> results = analysisService.recognizeBoxes(
                taskId, targets, normalizePurpose(purpose));
        Instant now = Instant.now();
        for (LearnAnalysisService.BoxRecognition result : results) {
            if (result.success()) {
                taskRepository.updateAnnotationRecognizedText(taskId, result.annotationId(), result.text(), now);
                items.put(result.annotationId(), new LearnBoxRecognizeView.Item(
                        result.annotationId(), true, result.text(), ""));
            } else {
                items.put(result.annotationId(), new LearnBoxRecognizeView.Item(
                        result.annotationId(), false, "", result.message()));
            }
        }
        List<LearnBoxRecognizeView.Item> ordered = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            ordered.add(items.getOrDefault(id,
                    new LearnBoxRecognizeView.Item(id, false, "", "未处理")));
        }
        return new LearnBoxRecognizeView(ordered);
    }

    /**
     * 删除标记框（ADR-0073 #128）：题目记录不删除，改为标记为正确；
     * 模型标注的 auto_status 保留，统计口径仍把自动判错但最终正确计为 FP。
     */
    @Transactional
    public void deleteAnnotation(CurrentActor actor, UUID taskId, UUID annotationId) {
        requireEditable(requireTask(actor, taskId));
        taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(annotationId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!taskRepository.markAnnotationCorrect(taskId, annotationId, Instant.now())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** 保存题目修改版本或切换原始/修改版本（ADR-0074 #142）。 */
    @Transactional
    public LearnAnnotationView updateQuestion(CurrentActor actor, UUID taskId, UUID annotationId,
                                              com.triagedeck.learn.api.LearnQuestionEditRequest request) {
        requireEditable(requireTask(actor, taskId));
        LearnAnnotationView existing = requireAnnotation(taskId, annotationId);
        String editedText = existing.editedQuestionText() == null ? "" : existing.editedQuestionText();
        if (request.questionText() != null) {
            editedText = request.questionText().strip();
        }
        String activeVersion = existing.activeVersion() == null ? "ORIGINAL" : existing.activeVersion();
        if (request.activeVersion() != null && !request.activeVersion().isBlank()) {
            activeVersion = request.activeVersion().strip().toUpperCase(Locale.ROOT);
        } else if (request.questionText() != null) {
            activeVersion = "EDITED";
        }
        if (!"ORIGINAL".equals(activeVersion) && !"EDITED".equals(activeVersion)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if ("EDITED".equals(activeVersion) && editedText.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (!taskRepository.updateAnnotationQuestion(taskId, annotationId, editedText,
                activeVersion, Instant.now())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return requireAnnotation(taskId, annotationId);
    }

    /** 多题合并为一题：合并文本写入首题修改版本，其余源题目保留并标记 merged_into（ADR-0074 #142）。 */
    @Transactional
    public LearnTaskView mergeQuestions(CurrentActor actor, UUID taskId,
                                        com.triagedeck.learn.api.LearnQuestionMergeRequest request) {
        requireEditable(requireTask(actor, taskId));
        List<UUID> ids = request.annotationIds().stream().distinct().toList();
        if (ids.size() < 2) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<LearnAnnotationView> all = taskRepository.findAnnotations(taskId);
        Map<UUID, LearnAnnotationView> byId = new HashMap<>();
        for (LearnAnnotationView annotation : all) {
            byId.put(annotation.id(), annotation);
        }
        List<LearnAnnotationView> selected = new ArrayList<>();
        for (UUID id : ids) {
            LearnAnnotationView annotation = byId.get(id);
            if (annotation == null || annotation.mergedInto() != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            selected.add(annotation);
        }
        UUID targetId = selected.get(0).id();
        List<String> texts = new ArrayList<>();
        for (LearnAnnotationView annotation : selected) {
            String text = displayedQuestionText(annotation);
            if (!text.isBlank()) {
                texts.add(text);
            }
        }
        String mergedText = truncate(String.join("\n", texts), 20000);
        if (mergedText.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        Instant now = Instant.now();
        taskRepository.updateAnnotationQuestion(taskId, targetId, mergedText, "EDITED", now);
        taskRepository.markAnnotationsMerged(taskId, ids.subList(1, ids.size()), targetId, now);
        log.info("action=learn_questions_merged taskId={} targetId={} sources={}",
                taskId, targetId, ids.size() - 1);
        return detail(actor, taskId);
    }

    /**
     * 识别前拖动图片页码排序（ADR-0093 / 任务 172）：仅未识别（PENDING/FAILED 且无已识别页）允许，
     * 按新顺序重写 ordinal；整任务/单页识别都按 ordinal 顺序执行。
     */
    @Transactional
    public LearnTaskView reorderImages(CurrentActor actor, UUID taskId,
                                       LearnImageOrderRequest request) {
        LearnTaskRepository.TaskRow task = requireTask(actor, taskId);
        if (!LearnTaskStatus.PENDING.name().equals(task.status())
                && !LearnTaskStatus.FAILED.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "识别中或已识别的任务不能调整图片顺序");
        }
        List<LearnTaskRepository.ImageRow> images = taskRepository.findImages(taskId);
        if (images.stream().anyMatch(image -> image.analyzedAt() != null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "已有图片完成识别，不能调整图片顺序");
        }
        List<UUID> ids = request.imageIds().stream().distinct().toList();
        Set<UUID> owned = new java.util.LinkedHashSet<>();
        for (LearnTaskRepository.ImageRow image : images) {
            owned.add(image.id());
        }
        if (ids.size() != images.size() || !owned.containsAll(ids)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片列表与任务当前图片不一致");
        }
        int offset = 100000 + images.size();
        for (int i = 0; i < ids.size(); i++) {
            taskRepository.updateImageOrdinal(taskId, ids.get(i), offset + i);
        }
        for (int i = 0; i < ids.size(); i++) {
            taskRepository.updateImageOrdinal(taskId, ids.get(i), i + 1);
        }
        return detail(actor, taskId);
    }

    /** 题集拖拽排序（ADR-0074 #142）。 */
    @Transactional
    public LearnTaskView reorderQuestions(CurrentActor actor, UUID taskId,
                                          com.triagedeck.learn.api.LearnQuestionOrderRequest request) {
        requireEditable(requireTask(actor, taskId));
        Set<UUID> owned = new java.util.HashSet<>();
        for (LearnAnnotationView annotation : taskRepository.findAnnotations(taskId)) {
            owned.add(annotation.id());
        }
        List<UUID> ids = request.annotationIds().stream().distinct().toList();
        if (!owned.containsAll(ids)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        taskRepository.updateAnnotationOrder(taskId, ids, Instant.now());
        return detail(actor, taskId);
    }

    /** 已生成总结的作业锁定标注与图片编辑：需先撤销总结（ADR-0100）。 */
    private static void requireEditable(LearnTaskRepository.TaskRow task) {
        if (LearnTaskStatus.SUMMARIZED.name().equals(task.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "summary already generated");
        }
    }

    private LearnAnnotationView requireAnnotation(UUID taskId, UUID annotationId) {
        return taskRepository.findAnnotations(taskId).stream()
                .filter(a -> a.id().equals(annotationId))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** 当前展示文本：优先修改版本（activeVersion=EDITED 且修改版本非空），否则原始题目。 */
    private static String displayedQuestionText(LearnAnnotationView annotation) {
        String edited = annotation.editedQuestionText() == null ? "" : annotation.editedQuestionText();
        if ("EDITED".equals(annotation.activeVersion()) && !edited.isBlank()) {
            return edited;
        }
        String original = annotation.questionText() == null ? "" : annotation.questionText();
        return original.isBlank() ? (annotation.stem() == null ? "" : annotation.stem()) : original;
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

    /** 作业关联了单元时，未精确关联章节的标记默认挂到该单元根章节（ADR-0116）。 */
    static Assignment withUnitFallback(Assignment assignment, TaskScope scope) {
        if (assignment.chapterId() != null || scope == null || scope.unitChapterId() == null) {
            return assignment;
        }
        return new Assignment(scope.unitChapterId(), null);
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

    record Assignment(UUID chapterId, UUID knowledgePointId) {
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
