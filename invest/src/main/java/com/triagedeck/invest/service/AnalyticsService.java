package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.repo.AdviceRepository;
import com.triagedeck.invest.repo.SettingsRepository;

@Service
public class AnalyticsService {

    private static final int DEFAULT_HORIZON = 5;

    private final AdviceRepository adviceRepository;
    private final SettingsRepository settingsRepository;

    public AnalyticsService(AdviceRepository adviceRepository, SettingsRepository settingsRepository) {
        this.adviceRepository = adviceRepository;
        this.settingsRepository = settingsRepository;
    }

    @Transactional(readOnly = true)
    public InvestViews.AnalyticsView performance(String ownerId, String groupBy, Instant from, Instant to) {
        Instant start = from == null ? Instant.now().minusSeconds(30L * 24 * 3600) : from;
        Instant end = to == null ? Instant.now() : to;
        List<Sample> samples = samples(ownerId, start, end);
        String normalized = groupBy == null ? "action" : groupBy;
        Map<String, List<Sample>> groups = new LinkedHashMap<>();
        for (Sample sample : samples) {
            groups.computeIfAbsent(keyOf(sample, normalized), k -> new ArrayList<>()).add(sample);
        }
        List<InvestViews.AnalyticsGroupView> groupViews = new ArrayList<>();
        for (Map.Entry<String, List<Sample>> entry : groups.entrySet()) {
            groupViews.add(group(entry.getKey(), entry.getValue()));
        }
        InvestViews.AnalyticsGroupView overall = group("ALL", samples);
        return new InvestViews.AnalyticsView(normalized, DEFAULT_HORIZON, samples.size(),
                overall.winRatePct(), overall.avgReturnPct(), groupViews);
    }

    public Map<String, Object> summary(String ownerId, Instant from, Instant to) {
        InvestViews.AnalyticsView byAction = performance(ownerId, "action", from, to);
        InvestViews.AnalyticsView byPrompt = performance(ownerId, "promptVersion", from, to);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("sampleCount", byAction.totalSamples());
        result.put("overallWinRatePct", byAction.overallWinRatePct());
        result.put("overallAvgReturnPct", byAction.overallAvgReturnPct());
        result.put("byAction", byAction.groups());
        result.put("byPromptVersion", byPrompt.groups());
        return result;
    }

    private List<Sample> samples(String ownerId, Instant from, Instant to) {
        List<Sample> result = new ArrayList<>();
        Map<UUID, String> promptNames = new LinkedHashMap<>();
        for (InvestRecords.PromptVersion prompt : settingsRepository.listPrompts(ownerId)) {
            promptNames.put(prompt.id(), "v" + prompt.versionNo() + " " + prompt.name());
        }
        for (InvestRecords.Advice advice : adviceRepository.listAdviceInRange(ownerId, from, to)) {
            InvestRecords.AdviceEval eval = adviceRepository.findEval(advice.id(), DEFAULT_HORIZON)
                    .orElse(null);
            if (eval == null) {
                continue;
            }
            String promptKey = advice.promptVersionId() == null ? "未归因"
                    : promptNames.getOrDefault(advice.promptVersionId(), advice.promptVersionId().toString());
            String ruleKey = advice.triggerRuleId() == null ? advice.triggerType()
                    : advice.triggerRuleId().toString();
            result.add(new Sample(advice, eval, promptKey, ruleKey));
        }
        return result;
    }

    private static String keyOf(Sample sample, String groupBy) {
        return switch (groupBy) {
            case "promptVersion" -> sample.promptKey();
            case "rule" -> sample.ruleKey();
            case "model" -> sample.advice().model();
            default -> sample.advice().action();
        };
    }

    private static InvestViews.AnalyticsGroupView group(String key, List<Sample> samples) {
        if (samples.isEmpty()) {
            return new InvestViews.AnalyticsGroupView(key, 0, 0, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO);
        }
        int correct = 0;
        BigDecimal totalReturn = BigDecimal.ZERO;
        BigDecimal totalDrawdown = BigDecimal.ZERO;
        for (Sample sample : samples) {
            if (sample.eval().correct()) {
                correct++;
            }
            totalReturn = totalReturn.add(sample.eval().returnPct());
            totalDrawdown = totalDrawdown.add(sample.eval().maxDrawdownPct());
        }
        BigDecimal count = BigDecimal.valueOf(samples.size());
        BigDecimal winRate = BigDecimal.valueOf(correct).multiply(BigDecimal.valueOf(100))
                .divide(count, 2, RoundingMode.HALF_UP);
        BigDecimal avgReturn = totalReturn.divide(count, 2, RoundingMode.HALF_UP);
        BigDecimal avgDrawdown = totalDrawdown.divide(count, 2, RoundingMode.HALF_UP);
        return new InvestViews.AnalyticsGroupView(key, samples.size(), correct, winRate, avgReturn,
                avgDrawdown);
    }

    private record Sample(InvestRecords.Advice advice, InvestRecords.AdviceEval eval, String promptKey,
                          String ruleKey) {
    }
}
