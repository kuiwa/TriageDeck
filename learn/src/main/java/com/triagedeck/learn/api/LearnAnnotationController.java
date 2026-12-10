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
}
