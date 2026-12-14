package com.triagedeck.learn.api;

import java.util.UUID;

import com.triagedeck.learn.service.LearnStageReportService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** 阶段汇总（契约 #49–#51）。 */
@RestController
public class LearnStageReportController {

    private final LearnStageReportService service;

    public LearnStageReportController(LearnStageReportService service) {
        this.service = service;
    }

    @PostMapping("/api/learn/stage-reports")
    @RequirePermission(obj = "learn", act = "write")
    public LearnStageReportView generate(@AuthenticationPrincipal CurrentActor actor,
                                          @Valid @RequestBody LearnStageReportRequest request,
                                          @RequestParam(required = false) String modelId) {
        return service.generate(actor, request, modelId);
    }

    @GetMapping("/api/learn/stage-reports")
    @RequirePermission(obj = "learn", act = "read")
    public LearnStageReportPage list(@AuthenticationPrincipal CurrentActor actor,
                                     @RequestParam(required = false) UUID childId,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        return service.list(actor, childId, page, size);
    }

    @GetMapping("/api/learn/stage-reports/{id}")
    @RequirePermission(obj = "learn", act = "read")
    public LearnStageReportView get(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return service.get(actor, id);
    }
}
