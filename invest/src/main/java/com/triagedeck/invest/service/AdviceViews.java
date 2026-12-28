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
                                     ObjectMapper objectMapper) {
        List<InvestViews.EvalView> evalViews = evals.stream().map(e -> new InvestViews.EvalView(
                e.horizonDays(), e.evalDate(), e.endPrice(), e.returnPct(), e.maxRunupPct(),
                e.maxDrawdownPct(), e.correct())).toList();
        return new InvestViews.AdviceView(advice.id(), advice.symbol(), advice.triggerType(),
                advice.triggerRuleId(), advice.triggerPrice(), advice.quoteSnapshot(),
                advice.ruleSnapshot(), advice.promptVersionId(), advice.iterationId(), advice.action(),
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
