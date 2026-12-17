package com.triagedeck.learn.api;

import java.util.UUID;

import com.triagedeck.learn.service.LearnTaskService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** 标注增删改（契约 #44–#46）。 */
@RestController
public class LearnAnnotationController {

    private final LearnTaskService service;

    public LearnAnnotationController(LearnTaskService service) {
        this.service = service;
    }

    @PostMapping("/api/learn/tasks/{taskId}/annotations")
    @RequirePermission(obj = "learn", act = "write")
    public LearnAnnotationView create(@AuthenticationPrincipal CurrentActor actor,
                                      @PathVariable UUID taskId,
                                      @Valid @RequestBody LearnAnnotationRequest request) {
        return service.addAnnotation(actor, taskId, request);
    }

    @PatchMapping("/api/learn/tasks/{taskId}/annotations/{annotationId}")
    @RequirePermission(obj = "learn", act = "write")
    public LearnAnnotationView update(@AuthenticationPrincipal CurrentActor actor,
                                      @PathVariable UUID taskId,
                                      @PathVariable UUID annotationId,
                                      @Valid @RequestBody LearnAnnotationRequest request) {
        return service.updateAnnotation(actor, taskId, annotationId, request);
    }

    @DeleteMapping("/api/learn/tasks/{taskId}/annotations/{annotationId}")
    @RequirePermission(obj = "learn", act = "write")
    public void delete(@AuthenticationPrincipal CurrentActor actor,
                       @PathVariable UUID taskId,
                       @PathVariable UUID annotationId) {
        service.deleteAnnotation(actor, taskId, annotationId);
    }

    /** 编辑题目文本/切换原始与修改版本（ADR-0074 #142）。 */
    @PatchMapping("/api/learn/tasks/{taskId}/annotations/{annotationId}/question")
    @RequirePermission(obj = "learn", act = "write")
    public LearnAnnotationView updateQuestion(@AuthenticationPrincipal CurrentActor actor,
                                              @PathVariable UUID taskId,
                                              @PathVariable UUID annotationId,
                                              @Valid @RequestBody LearnQuestionEditRequest request) {
        return service.updateQuestion(actor, taskId, annotationId, request);
    }

    /** 单框重新识别（ADR-0078 #149）：只用 OCR，可传当前未保存框坐标。 */
    @PostMapping("/api/learn/tasks/{taskId}/annotations/{annotationId}/recognize-box")
    @RequirePermission(obj = "learn", act = "write")
    public LearnAnnotationView recognizeBox(@AuthenticationPrincipal CurrentActor actor,
                                            @PathVariable UUID taskId,
                                            @PathVariable UUID annotationId,
                                            @RequestParam(required = false) String purpose,
                                            @RequestBody(required = false) LearnBoxOverrideRequest request) {
        return service.recognizeBox(actor, taskId, annotationId, request, purpose);
    }

    /** 批量重新识别标记框文字（ADR-0078 #149）：多个框拼图一次 OCR（单次最多 8 个）。 */
    @PostMapping("/api/learn/tasks/{taskId}/annotations/recognize-boxes")
    @RequirePermission(obj = "learn", act = "write")
    public LearnBoxRecognizeView recognizeBoxes(@AuthenticationPrincipal CurrentActor actor,
                                                @PathVariable UUID taskId,
                                                @RequestParam(required = false) String purpose,
                                                @Valid @RequestBody LearnBoxRecognizeRequest request) {
        return service.recognizeBoxes(actor, taskId, request, purpose);
    }

    /** 多题合并为一题，合并后的新题写入首题修改版本并入库（ADR-0074 #142）。 */
    @PostMapping("/api/learn/tasks/{taskId}/annotations/merge")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView mergeQuestions(@AuthenticationPrincipal CurrentActor actor,
                                        @PathVariable UUID taskId,
                                        @Valid @RequestBody LearnQuestionMergeRequest request) {
        return service.mergeQuestions(actor, taskId, request);
    }

    /** 题集拖拽排序（ADR-0074 #142）。 */
    @PatchMapping("/api/learn/tasks/{taskId}/annotations/order")
    @RequirePermission(obj = "learn", act = "write")
    public LearnTaskView reorderQuestions(@AuthenticationPrincipal CurrentActor actor,
                                          @PathVariable UUID taskId,
                                          @Valid @RequestBody LearnQuestionOrderRequest request) {
        return service.reorderQuestions(actor, taskId, request);
    }
}
