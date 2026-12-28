package com.triagedeck.invest.service;

import java.util.List;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestRecords;

final class AdviceViews {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private AdviceViews() {
    }

    static InvestViews.AdviceView of(InvestRecords.Advice advice, List<InvestRecords.AdviceEval> evals,
                                     ObjectMapper objectMapper,
                                     java.util.Optional<InvestRecords.PromptVersion> prompt) {
        List<InvestViews.EvalView> evalViews = evals.stream().map(e -> new InvestViews.EvalView(
                e.horizonDays(), e.evalDate(), e.endPrice(), e.returnPct(), e.maxRunupPct(),
                e.maxDrawdownPct(), e.correct())).toList();
        String promptName = prompt.map(p -> "v" + p.versionNo() + " " + p.name()).orElse("");
        String systemPrompt = advice.systemPromptSnapshot() != null && !advice.systemPromptSnapshot().isBlank()
                ? advice.systemPromptSnapshot()
                : prompt.map(InvestRecords.PromptVersion::systemPrompt).orElse("");
        String userTemplate = prompt.map(InvestRecords.PromptVersion::userTemplate).orElse("");
        return new InvestViews.AdviceView(advice.id(), advice.symbol(), advice.triggerType(),
                advice.triggerRuleId(), advice.triggerPrice(), advice.quoteSnapshot(),
                advice.ruleSnapshot(), advice.promptVersionId(), promptName, systemPrompt, userTemplate,
                advice.systemPromptSnapshot(), advice.userPromptSnapshot(), advice.contextSnapshot(),
                advice.dataQuality(), advice.longTermView(), advice.midTermView(), advice.shortTermView(),
                advice.iterationId(), advice.action(),
                advice.confidence(), advice.summary(), list(advice.reasons(), objectMapper),
                list(advice.risks(), objectMapper), advice.model(), advice.evalStatus(),
                advice.humanLabel(), advice.feedbackNote(), advice.createdAt(), evalViews,
                "PENDING".equals(advice.evalStatus()));
    }

    private static List<String> list(String json, ObjectMapper objectMapper) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, STRING_LIST);
        } catch (Exception exception) {
            return List.of();
        }
    }
}
