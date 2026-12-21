package com.triagedeck.learn.api;

import java.util.UUID;

import com.triagedeck.learn.service.LearnTaskService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;

/** 上传任务与图片（契约 #36–#43）。 */
@RestController
public class LearnTaskController {

    private final LearnTaskService service;

    public LearnTaskController(LearnTaskService service) {
        this.service = service;
    }

    @PostMapping("/api/learn/tasks")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView create(@AuthenticationPrincipal CurrentActor actor,
                                @Valid @RequestBody LearnTaskCreateRequest request) {
        return service.create(actor, request);
    }

    @GetMapping("/api/learn/tasks")
    @RequirePermission(obj = "learn", act = "read")
    public LearnTaskPage list(@AuthenticationPrincipal CurrentActor actor,
                              @RequestParam(required = false) UUID childId,
                              @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return service.list(actor, childId, page, size);
    }

    /** 教材根级单元选项（ADR-0050 §2）。 */
    @GetMapping("/api/learn/tasks/units")
    @RequirePermission(obj = "learn", act = "read")
    public java.util.List<LearnUnitView> units(@AuthenticationPrincipal CurrentActor actor,
                                               @RequestParam UUID gradeId) {
        return service.units(actor, gradeId);
    }

    /** 当前任务绑定教材的章节（ADR-0052 #68b）。 */
    @GetMapping("/api/learn/tasks/{taskId}/chapters")
    @RequirePermission(obj = "learn", act = "read")
    public java.util.List<LearnChapterView> chapters(@AuthenticationPrincipal CurrentActor actor,
                                                     @PathVariable UUID taskId) {
        return service.taskChapters(actor, taskId);
    }

    @GetMapping("/api/learn/tasks/{taskId}")
    @RequirePermission(obj = "learn", act = "read")
    public LearnTaskView detail(@AuthenticationPrincipal CurrentActor actor,
                                @PathVariable UUID taskId) {
        return service.detail(actor, taskId);
    }

    /** 识别进度轮询用的轻量状态（ADR-0107）。 */
    @GetMapping("/api/learn/tasks/{taskId}/status")
    @RequirePermission(obj = "learn", act = "read")
    public LearnTaskStatusView status(@AuthenticationPrincipal CurrentActor actor,
                                      @PathVariable UUID taskId) {
        return service.taskStatus(actor, taskId);
    }

    /** 作业专用识别提示词（ADR-0117，权限同设置页 learn:configure）。 */
    @PutMapping("/api/learn/tasks/{taskId}/recognize-prompt")
    @RequirePermission(obj = "learn", act = "configure")
    public LearnTaskView updateRecognizePrompt(@AuthenticationPrincipal CurrentActor actor,
                                               @PathVariable UUID taskId,
                                               @Valid @RequestBody LearnTaskPromptRequest request) {
        return service.updateRecognizePrompt(actor, taskId, request.recognizePromptExtra());
    }

    /** 修改作业备注（ADR-0113）。 */
    @PutMapping("/api/learn/tasks/{taskId}/note")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView updateNote(@AuthenticationPrincipal CurrentActor actor,
                                    @PathVariable UUID taskId,
                                    @Valid @RequestBody LearnTaskNoteRequest request) {
        return service.updateNote(actor, taskId, request.note());
    }

    @DeleteMapping("/api/learn/tasks/{taskId}")
    @RequirePermission(obj = "learn", act = "write")
    public void delete(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID taskId) {
        service.deleteTask(actor, taskId);
    }

    /** 修改任务信息（ADR-0056 #83 / ADR-0057 #93）。 */
    @PatchMapping("/api/learn/tasks/{taskId}")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView update(@AuthenticationPrincipal CurrentActor actor,
                                @PathVariable UUID taskId,
                                @Valid @RequestBody LearnTaskUpdateRequest request) {
        return service.update(actor, taskId, request);
    }

    /** 废弃/恢复任务（ADR-0061 #104）。 */
    @PostMapping("/api/learn/tasks/{taskId}/deprecate")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView deprecate(@AuthenticationPrincipal CurrentActor actor,
                                   @PathVariable UUID taskId,
                                   @RequestParam(required = false, defaultValue = "true") boolean deprecated) {
        return service.setDeprecated(actor, taskId, deprecated);
    }

    /** 按当前任务教材/单元重新关联未挂章节的错题（ADR-0058 #95）。 */
    @PostMapping("/api/learn/tasks/{taskId}/reassociate")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView reassociate(@AuthenticationPrincipal CurrentActor actor,
                                     @PathVariable UUID taskId) {
        return service.reassociate(actor, taskId);
    }

    /** 复制任务（ADR-0056 #87）：只复制创建信息和图片。 */
    @PostMapping("/api/learn/tasks/{taskId}/copy")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView copy(@AuthenticationPrincipal CurrentActor actor,
                              @PathVariable UUID taskId) {
        return service.copy(actor, taskId);
    }

    @PostMapping(value = "/api/learn/tasks/{taskId}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequirePermission(obj = "learn", act = "write")
    public LearnImageView upload(@AuthenticationPrincipal CurrentActor actor,
                                 @PathVariable UUID taskId,
                                 @RequestPart("file") MultipartFile file) {
        return service.addImage(actor, taskId, file);
    }

    /** 识别前拖动图片页码排序（ADR-0093 / 任务 172）。 */
    @PatchMapping("/api/learn/tasks/{taskId}/images/order")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView reorderImages(@AuthenticationPrincipal CurrentActor actor,
                                       @PathVariable UUID taskId,
                                       @Valid @RequestBody LearnImageOrderRequest request) {
        return service.reorderImages(actor, taskId, request);
    }

    /** 图片必须带 Bearer 才能读：不暴露可猜的静态 URL。 */
    /** 读取图片：variant=preview 返回缩放预览；带 ETag 支持 304 缓存（ADR-0056 #88）。 */
    @GetMapping("/api/learn/tasks/{taskId}/images/{imageId}")
    @RequirePermission(obj = "learn", act = "read")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal CurrentActor actor,
                                        @PathVariable UUID taskId,
                                        @PathVariable UUID imageId,
                                        @RequestParam(required = false, defaultValue = "original") String variant,
                                        @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        LearnTaskService.ImageContent content = service.openImage(actor, taskId, imageId, variant);
        if (content.etag() != null && content.etag().equals(ifNoneMatch)) {
            return ResponseEntity.status(304)
                    .header("ETag", content.etag())
                    .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePrivate())
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePrivate())
                .header("ETag", content.etag() == null ? "" : content.etag())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + content.fileName().replace("\"", "") + "\"")
                .body(content.bytes());
    }

    /** 结构化完整试卷文档（ADR-0082 / 任务 159）。 */
    @GetMapping("/api/learn/tasks/{taskId}/document")
    @RequirePermission(obj = "learn", act = "read")
    public ExamDocument document(@AuthenticationPrincipal CurrentActor actor,
                                 @PathVariable UUID taskId) {
        return service.examDocument(actor, taskId);
    }

    /** 全题集移除/恢复题目或块（ADR-0085）。 */
    @PutMapping("/api/learn/tasks/{taskId}/document/removed")
    @RequirePermission(obj = "learn", act = "write")
    public ExamDocument setDocumentRemoved(@AuthenticationPrincipal CurrentActor actor,
                                           @PathVariable UUID taskId,
                                           @Valid @RequestBody LearnExamDocumentRemovedRequest request) {
        return service.setExamDocumentRemoved(actor, taskId, request.targetId(), request.removed());
    }

    /** 编辑结构化试卷内容块：文字/图片并排/移动/还原（ADR-0089）。 */
    @PatchMapping("/api/learn/tasks/{taskId}/document/blocks/{blockId}")
    @RequirePermission(obj = "learn", act = "write")
    public ExamDocument updateDocumentBlock(@AuthenticationPrincipal CurrentActor actor,
                                            @PathVariable UUID taskId,
                                            @PathVariable UUID blockId,
                                            @Valid @RequestBody LearnExamBlockUpdateRequest request) {
        return service.updateExamDocumentBlock(actor, taskId, blockId, request);
    }

    /** 人工改判小题错题状态（ADR-0091）。 */
    @PutMapping("/api/learn/tasks/{taskId}/document/question-status")
    @RequirePermission(obj = "learn", act = "write")
    public ExamDocument setDocumentQuestionStatus(@AuthenticationPrincipal CurrentActor actor,
                                                  @PathVariable UUID taskId,
                                                  @Valid @RequestBody LearnExamQuestionStatusRequest request) {
        return service.setExamQuestionStatus(actor, taskId, request);
    }

    /** 去手写单块保留原文/重新清洗（ADR-0095）。 */
    @PutMapping("/api/learn/tasks/{taskId}/document/handwriting")
    @RequirePermission(obj = "learn", act = "write")
    public ExamDocument setDocumentBlockHandwriting(@AuthenticationPrincipal CurrentActor actor,
                                                    @PathVariable UUID taskId,
                                                    @Valid @RequestBody LearnExamBlockHandwritingRequest request) {
        return service.setExamBlockHandwriting(actor, taskId, request);
    }

    /** 向大题资料或小题追加文字块（ADR-0089）。 */
    @PostMapping("/api/learn/tasks/{taskId}/document/blocks")
    @RequirePermission(obj = "learn", act = "write")
    public ExamDocument addDocumentBlock(@AuthenticationPrincipal CurrentActor actor,
                                         @PathVariable UUID taskId,
                                         @Valid @RequestBody LearnExamBlockAddRequest request) {
        return service.addExamDocumentBlock(actor, taskId, request);
    }

    /** OCR 图片块裁剪资产（ADR-0082 / 任务 159）。 */
    @GetMapping("/api/learn/tasks/{taskId}/assets/{assetId}")
    @RequirePermission(obj = "learn", act = "read")
    public ResponseEntity<byte[]> asset(@AuthenticationPrincipal CurrentActor actor,
                                        @PathVariable UUID taskId,
                                        @PathVariable UUID assetId) {
        LearnTaskService.ImageContent content = service.examAsset(actor, taskId, assetId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + content.fileName().replace("\"", "") + "\"")
                .body(content.bytes());
    }

    @DeleteMapping("/api/learn/tasks/{taskId}/images/{imageId}")
    @RequirePermission(obj = "learn", act = "write")
    public void deleteImage(@AuthenticationPrincipal CurrentActor actor,
                            @PathVariable UUID taskId,
                            @PathVariable UUID imageId) {
        service.deleteImage(actor, taskId, imageId);
    }

    /** 整任务识别（只能一次；purpose 可切换用于对比，ADR-0069 #122/#123）。 */
    @PostMapping("/api/learn/tasks/{taskId}/analyze")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView analyze(@AuthenticationPrincipal CurrentActor actor,
                                 @PathVariable UUID taskId,
                                 @RequestParam(required = false) String modelId,
                                 @RequestParam(required = false) String purpose) {
        return service.startAnalysis(actor, taskId, modelId, purpose);
    }

    /** 单张图片识别（每页只能一次，ADR-0054 #76 / ADR-0069 #122）。 */
    @PostMapping("/api/learn/tasks/{taskId}/images/{imageId}/analyze")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView analyzeImage(@AuthenticationPrincipal CurrentActor actor,
                                      @PathVariable UUID taskId,
                                      @PathVariable UUID imageId,
                                      @RequestParam(required = false) String modelId,
                                      @RequestParam(required = false) String purpose) {
        return service.startImageAnalysis(actor, taskId, imageId, modelId, purpose);
    }

    /** 单图识别管线诊断（ADR-0054 #80）：OCR 原始输出与各阶段计数。 */
    @GetMapping("/api/learn/tasks/{taskId}/images/{imageId}/diagnostics")
    @RequirePermission(obj = "learn", act = "read")
    public LearnImageDiagnosticsView diagnostics(@AuthenticationPrincipal CurrentActor actor,
                                                 @PathVariable UUID taskId,
                                                 @PathVariable UUID imageId) {
        return service.imageDiagnostics(actor, taskId, imageId);
    }
}
