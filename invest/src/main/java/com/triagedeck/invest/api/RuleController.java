package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.RuleService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest/rules")
public class RuleController {

    private final RuleService ruleService;

    public RuleController(RuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.RuleView> list(@AuthenticationPrincipal CurrentActor actor) {
        return ruleService.list(actor.subject());
    }

    @PostMapping
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.RuleView create(@AuthenticationPrincipal CurrentActor actor,
                                       @RequestBody InvestRequests.RuleRequest request) {
        return ruleService.create(actor.subject(), request);
    }

    @PatchMapping("/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.RuleView update(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id,
                                       @RequestBody InvestRequests.RuleRequest request) {
        return ruleService.update(actor.subject(), id, request);
    }

    @DeleteMapping("/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public void delete(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        ruleService.delete(actor.subject(), id);
    }
}
