package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.IterationService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest/iterations")
public class IterationController {

    private final IterationService iterationService;

    public IterationController(IterationService iterationService) {
        this.iterationService = iterationService;
    }

    @GetMapping
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.IterationView> list(@AuthenticationPrincipal CurrentActor actor) {
        return iterationService.list(actor.subject());
    }

    @PostMapping
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.IterationView create(@AuthenticationPrincipal CurrentActor actor,
                                            @RequestBody InvestRequests.IterationCreateRequest request) {
        return iterationService.create(actor.subject(), request, "MANUAL");
    }

    @GetMapping("/{id}")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.IterationView detail(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return iterationService.detail(actor.subject(), id);
    }

    @PostMapping("/{id}/proposals/{proposalId}/decide")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.IterationView decide(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id,
                                            @PathVariable UUID proposalId,
                                            @RequestBody InvestRequests.ProposalDecisionRequest request) {
        return iterationService.decide(actor.subject(), id, proposalId, request);
    }

    @PostMapping("/{id}/apply")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.IterationView apply(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return iterationService.apply(actor.subject(), id);
    }

    @PostMapping("/{id}/rollback")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.IterationView rollback(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return iterationService.rollback(actor.subject(), id);
    }

    @PostMapping("/{id}/retro")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.IterationView retro(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return iterationService.retro(actor.subject(), id);
    }
}
