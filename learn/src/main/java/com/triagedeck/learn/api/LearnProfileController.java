package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.service.LearnProfileService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** 档案、孩子与年级（契约 #24–#31）。 */
@RestController
public class LearnProfileController {

    private final LearnProfileService service;

    public LearnProfileController(LearnProfileService service) {
        this.service = service;
    }

    @GetMapping("/api/learn/profile")
    @RequirePermission(obj = "learn", act = "read")
    public LearnProfileView profile(@AuthenticationPrincipal CurrentActor actor) {
        return service.getProfile(actor);
    }

    @PutMapping("/api/learn/profile")
    @RequirePermission(obj = "learn", act = "write")
    public LearnProfileView saveProfile(@AuthenticationPrincipal CurrentActor actor,
                                        @Valid @RequestBody LearnProfileRequest request) {
        return service.saveProfile(actor, request.displayName(), request.role());
    }

    @GetMapping("/api/learn/children")
    @RequirePermission(obj = "learn", act = "read")
    public List<LearnChildView> children(@AuthenticationPrincipal CurrentActor actor) {
        return service.listChildren(actor);
    }

    @PostMapping("/api/learn/children")
    @RequirePermission(obj = "learn", act = "write")
    public LearnChildView createChild(@AuthenticationPrincipal CurrentActor actor,
                                      @Valid @RequestBody LearnChildRequest request) {
        return service.createChild(actor, request);
    }

    @DeleteMapping("/api/learn/children/{childId}")
    @RequirePermission(obj = "learn", act = "write")
    public void deleteChild(@AuthenticationPrincipal CurrentActor actor,
                            @PathVariable UUID childId) {
        service.deleteChild(actor, childId);
    }

    @PostMapping("/api/learn/children/{childId}/grades")
    @RequirePermission(obj = "learn", act = "write")
    public LearnGradeView addGrade(@AuthenticationPrincipal CurrentActor actor,
                                   @PathVariable UUID childId,
                                   @Valid @RequestBody LearnGradeRequest request) {
        return service.addGrade(actor, childId, request);
    }

    /** 修改档案年级/教材（教材失效后重新选择，ADR-0069 #48）。 */
    @PutMapping("/api/learn/children/{childId}/grades/{gradeId}")
    @RequirePermission(obj = "learn", act = "write")
    public LearnGradeView updateGrade(@AuthenticationPrincipal CurrentActor actor,
                                      @PathVariable UUID childId,
                                      @PathVariable UUID gradeId,
                                      @Valid @RequestBody LearnGradeRequest request) {
        return service.updateGrade(actor, childId, gradeId, request);
    }

    @PostMapping("/api/learn/children/{childId}/grades/{gradeId}/effective")
    @RequirePermission(obj = "learn", act = "write")
    public LearnGradeView markEffective(@AuthenticationPrincipal CurrentActor actor,
                                        @PathVariable UUID childId,
                                        @PathVariable UUID gradeId) {
        return service.markEffective(actor, childId, gradeId);
    }

    @DeleteMapping("/api/learn/children/{childId}/grades/{gradeId}/effective")
    @RequirePermission(obj = "learn", act = "write")
    public LearnGradeView unmarkEffective(@AuthenticationPrincipal CurrentActor actor,
                                          @PathVariable UUID childId,
                                          @PathVariable UUID gradeId) {
        return service.unmarkEffective(actor, childId, gradeId);
    }

    @GetMapping("/api/learn/children/{childId}/grades/{gradeId}/impact")
    @RequirePermission(obj = "learn", act = "read")
    public LearnGradeImpactView gradeImpact(@AuthenticationPrincipal CurrentActor actor,
                                            @PathVariable UUID childId,
                                            @PathVariable UUID gradeId) {
        return service.gradeImpact(actor, childId, gradeId);
    }

    @DeleteMapping("/api/learn/children/{childId}/grades/{gradeId}")
    @RequirePermission(obj = "learn", act = "write")
    public void deleteGrade(@AuthenticationPrincipal CurrentActor actor,
                            @PathVariable UUID childId,
                            @PathVariable UUID gradeId) {
        service.deleteGrade(actor, childId, gradeId);
    }
}
