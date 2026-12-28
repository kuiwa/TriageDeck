package com.triagedeck.invest.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class InvestRecords {

    private InvestRecords() {
    }

    public record WatchItem(UUID id, String symbol, String name, String type, int sortOrder, Instant createdAt) {
    }

    public record Trade(UUID id, String symbol, String side, BigDecimal quantity, BigDecimal price,
                        BigDecimal fee, Instant tradedAt, String note, UUID reversesTradeId,
                        BigDecimal quantityBefore, BigDecimal quantityAfter, Instant createdAt) {
    }

    public record Position(String symbol, BigDecimal quantity, BigDecimal avgCost,
                           BigDecimal realizedPnl, Instant updatedAt) {
    }

    public record Rule(UUID id, String ownerId, String symbol, String ruleType, BigDecimal threshold,
                       boolean enabled, int cooldownSeconds, boolean aiEnabled, Instant lastTriggeredAt,
                       Instant createdAt, Instant updatedAt) {
    }

    public record AiSetting(String ownerId, boolean enabled, boolean triggerOnRule,
                            boolean autoIterationReview, boolean dailySummaryEnabled,
                            String dailySummaryTime, int cooldownSeconds, boolean notifyEnabled,
                            String modelId, UUID activePromptVersionId, String investmentHorizon,
                            String riskTolerance, BigDecimal maxSingleWeightPct, BigDecimal maxDrawdownPct,
                            int historyYears, Instant createdAt, Instant updatedAt) {
    }

    public record PromptVersion(UUID id, String ownerId, int versionNo, String name,
                                String systemPrompt, String userTemplate, String note, Instant createdAt) {
    }

    public record Advice(UUID id, String symbol, String triggerType, UUID triggerRuleId,
                         BigDecimal triggerPrice, String quoteSnapshot, String ruleSnapshot,
                         String contextSnapshot, String systemPromptSnapshot, String userPromptSnapshot,
                         String dataQuality, UUID promptVersionId, UUID iterationId, String action,
                         BigDecimal confidence, String summary, String reasons, String risks, String model,
                         String longTermView, String midTermView, String shortTermView,
                         String evalStatus, String humanLabel, String feedbackNote, Instant createdAt) {
    }

    public record AdviceEval(UUID adviceId, int horizonDays, LocalDate evalDate, BigDecimal endPrice,
                             BigDecimal returnPct, BigDecimal maxRunupPct, BigDecimal maxDrawdownPct,
                             boolean correct, Instant createdAt) {
    }

    public record Iteration(UUID id, String ownerId, String title, Instant scopeFrom, Instant scopeTo,
                            String triggerType, String status, int sampleCount, String note,
                            String metricsBaseline, String metricsFollowup, String llmDiagnosis,
                            String llmRetro, Instant appliedAt, Instant followupDueAt,
                            Instant createdAt, Instant updatedAt) {
    }

    public record Proposal(UUID id, UUID iterationId, String changeType, UUID targetId,
                           String currentValue, String proposedValue, String rationale,
                           String expectedEffect, String risk, BigDecimal confidence,
                           String status, Instant decidedAt, Instant appliedAt,
                           String appliedRef, Instant createdAt) {
    }

    public record DailyBar(String symbol, LocalDate tradeDate, BigDecimal open, BigDecimal high,
                           BigDecimal low, BigDecimal close, BigDecimal prevClose, BigDecimal volume,
                           BigDecimal amount, BigDecimal changePct, String source) {
    }

    public record IndicatorSnapshot(String symbol, LocalDate tradeDate, String benchmarkSymbol,
                                    String metrics, Instant computedAt) {
    }

    public record Valuation(String symbol, LocalDate tradeDate, BigDecimal peTtm, BigDecimal pb,
                            BigDecimal dividendYield, BigDecimal pePct5y, BigDecimal pbPct5y,
                            String source, Instant fetchedAt) {
    }

    public record HistorySync(String symbol, String status, int years, int qfqBars, int rawBars,
                              LocalDate earliestDate, LocalDate latestDate, String lastError,
                              Instant requestedAt, Instant startedAt, Instant finishedAt) {
    }

    public record MinuteBar(String symbol, String period, Instant tradeTime, BigDecimal open,
                            BigDecimal high, BigDecimal low, BigDecimal close, BigDecimal volume,
                            BigDecimal amount) {
    }

    public record Notification(UUID id, String ownerId, UUID adviceId, String channel, String title,
                               String body, String status, Instant readAt, int retryCount,
                               String lastError, Instant createdAt) {
    }

    public record NotifyChannel(UUID id, String ownerId, String channelType, String name,
                                String endpointCipher, String secretCipher, boolean enabled,
                                Instant createdAt, Instant updatedAt) {
    }

    public record PositionSnapshot(String symbol, BigDecimal quantity, BigDecimal avgCost,
                                   BigDecimal realizedPnl) {
    }
}
