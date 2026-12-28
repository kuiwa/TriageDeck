package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.AdviceService;
import com.triagedeck.invest.service.AnalyticsService;
import com.triagedeck.invest.service.EvaluationService;
import com.triagedeck.invest.service.IterationService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest")
public class AdviceController {

    private final AdviceService adviceService;
    private final AnalyticsService analyticsService;
    private final IterationService iterationService;
    private final EvaluationService evaluationService;

    public AdviceController(AdviceService adviceService, AnalyticsService analyticsService,
                            IterationService iterationService, EvaluationService evaluationService) {
        this.adviceService = adviceService;
        this.analyticsService = analyticsService;
        this.iterationService = iterationService;
        this.evaluationService = evaluationService;
    }

    @PostMapping("/advice/analyze")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.AdviceView analyze(@AuthenticationPrincipal CurrentActor actor,
                                          @RequestBody InvestRequests.AnalyzeRequest request) {
        return adviceService.analyzeManually(actor.subject(), request);
    }

    @GetMapping("/advice")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.AdviceView> list(@AuthenticationPrincipal CurrentActor actor,
                                             @RequestParam(value = "symbol", required = false) String symbol,
                                             @RequestParam(value = "limit", defaultValue = "100") int limit) {
        return adviceService.list(actor.subject(), symbol, limit);
    }

    @GetMapping("/advice/{id}")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.AdviceView detail(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return adviceService.detail(actor.subject(), id);
    }

    @PostMapping("/advice/{id}/feedback")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.AdviceView feedback(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id,
                                           @RequestBody InvestRequests.FeedbackRequest request) {
        return adviceService.feedback(actor.subject(), id, request);
    }

    @PostMapping("/advice/evaluate")
    @RequirePermission(obj = "invest", act = "write")
    public int evaluateNow() {
        return evaluationService.evaluatePending();
    }

    @GetMapping("/analytics/advice-performance")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.AnalyticsView performance(@AuthenticationPrincipal CurrentActor actor,
                                                 @RequestParam(value = "groupBy", defaultValue = "action") String groupBy,
                                                 @RequestParam(value = "from", required = false) String from,
                                                 @RequestParam(value = "to", required = false) String to) {
        return analyticsService.performance(actor.subject(), groupBy, parseInstant(from), parseInstant(to));
    }

    private static java.time.Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return java.time.Instant.parse(value.trim());
        } catch (Exception exception) {
            throw com.triagedeck.invest.domain.InvestException.validation("时间格式应为 ISO-8601 UTC");
        }
    }
}
