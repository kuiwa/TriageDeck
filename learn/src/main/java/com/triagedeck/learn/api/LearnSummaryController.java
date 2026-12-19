package com.triagedeck.learn.api;

import java.util.UUID;

import com.triagedeck.learn.service.LearnSummaryService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 单任务总结（契约 #47–#48）。 */
@RestController
public class LearnSummaryController {

    private final LearnSummaryService service;

    public LearnSummaryController(LearnSummaryService service) {
        this.service = service;
    }

    @PostMapping("/api/learn/tasks/{taskId}/summary")
    @RequirePermission(obj = "learn", act = "write")
    public LearnSummaryView generate(@AuthenticationPrincipal CurrentActor actor,
                                     @PathVariable UUID taskId,
                                     @RequestParam(required = false) String modelId) {
        return service.generate(actor, taskId, modelId);
    }

    @DeleteMapping("/api/learn/tasks/{taskId}/summary")
    @RequirePermission(obj = "learn", act = "write")
    public void undo(@AuthenticationPrincipal CurrentActor actor,
                     @PathVariable UUID taskId) {
        service.undo(actor, taskId);
    }

    @GetMapping("/api/learn/tasks/{taskId}/summary")
    @RequirePermission(obj = "learn", act = "read")
    public LearnSummaryView get(@AuthenticationPrincipal CurrentActor actor,
                               @PathVariable UUID taskId) {
        return service.get(actor, taskId);
    }
}
