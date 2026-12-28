package com.triagedeck.invest.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class InvestViews {

    private InvestViews() {
    }

    public record MeView(String userId, String username, List<String> roles, boolean enabled,
                         List<PermissionView> permissions) {
    }

    public record PermissionView(String obj, String act) {
    }

    public record InstrumentView(String symbol, String name, String type, String exchange) {
    }

    public record QuoteView(String symbol, String name, String type, BigDecimal price, BigDecimal prevClose,
                            BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal change,
                            BigDecimal changePct, BigDecimal volume, BigDecimal amount,
                            Instant quoteTime, String source, boolean stale) {
    }

    public record BarView(String time, BigDecimal open, BigDecimal high, BigDecimal low, BigDecimal close,
                          BigDecimal volume, BigDecimal amount, BigDecimal changePct) {
    }

    public record HistoryView(String symbol, String period, LocalDate sourceDate, List<BarView> bars) {
    }

    public record WatchItemView(UUID id, String symbol, String name, String type, int sortOrder,
                                QuoteView quote) {
    }

    public record TradeView(UUID id, String symbol, String side, BigDecimal quantity, BigDecimal price,
                            BigDecimal fee, Instant tradedAt, String note, UUID reversesTradeId,
                            BigDecimal quantityBefore, BigDecimal quantityAfter, Instant createdAt,
                            boolean reversed) {
    }

    public record HoldingView(String symbol, String name, BigDecimal quantity, BigDecimal avgCost,
                              BigDecimal price, BigDecimal marketValue, BigDecimal costValue,
                              BigDecimal pnl, BigDecimal pnlPct, BigDecimal dayPnl,
                              BigDecimal realizedPnl, BigDecimal weightPct, String source, boolean stale) {
    }

    public record PortfolioView(BigDecimal totalMarketValue, BigDecimal totalCostValue,
                                BigDecimal totalPnl, BigDecimal totalPnlPct, BigDecimal dayPnl,
                                BigDecimal realizedPnl, List<HoldingView> positions) {
    }

    public record RuleView(UUID id, String symbol, String ruleType, BigDecimal threshold, boolean enabled,
                           int cooldownSeconds, boolean aiEnabled, Instant lastTriggeredAt,
                           Instant createdAt, Instant updatedAt) {
    }

    public record AiSettingView(boolean enabled, boolean triggerOnRule, boolean autoIterationReview,
                                boolean dailySummaryEnabled, String dailySummaryTime, int cooldownSeconds,
                                boolean notifyEnabled, String modelId, UUID activePromptVersionId,
                                String activePromptName, String investmentHorizon, String riskTolerance,
                                BigDecimal maxSingleWeightPct, BigDecimal maxDrawdownPct, int historyYears) {
    }

    public record PromptVersionView(UUID id, int versionNo, String name, String systemPrompt,
                                    String userTemplate, String note, Instant createdAt, boolean active) {
    }

    public record AdviceView(UUID id, String symbol, String triggerType, UUID triggerRuleId,
                             BigDecimal triggerPrice, String quoteSnapshot, String ruleSnapshot,
                             UUID promptVersionId, String promptVersionName, String systemPrompt,
                             String userTemplate, String systemPromptSnapshot, String userPromptSnapshot,
                             String contextSnapshot, String dataQuality, String longTermView,
                             String midTermView, String shortTermView, UUID iterationId, String action,
                             BigDecimal confidence, String summary, List<String> reasons, List<String> risks,
                             String model, String evalStatus, String humanLabel, String feedbackNote,
                             Instant createdAt, List<EvalView> evals, boolean pending) {
    }

    public record PromptPreviewView(String promptVersionName, String systemPrompt, String userPrompt,
                                    String context, String dataQuality) {
    }

    public record SnapshotView(String symbol, LocalDate tradeDate, String benchmarkSymbol, String metrics,
                               LocalDate valuationDate, BigDecimal peTtm, BigDecimal pb,
                               BigDecimal dividendYield, BigDecimal pePct5y, BigDecimal pbPct5y) {
    }

    public record HistorySyncView(String symbol, String status, int years, int qfqBars, int rawBars,
                                  LocalDate earliestDate, LocalDate latestDate, String lastError,
                                  Instant requestedAt, Instant startedAt, Instant finishedAt) {
    }

    public record EvalView(int horizonDays, LocalDate evalDate, BigDecimal endPrice, BigDecimal returnPct,
                           BigDecimal maxRunupPct, BigDecimal maxDrawdownPct, boolean correct) {
    }

    public record AnalyticsGroupView(String key, int sampleCount, int correctCount, BigDecimal winRatePct,
                                     BigDecimal avgReturnPct, BigDecimal avgMaxDrawdownPct) {
    }

    public record AnalyticsView(String groupBy, int horizonDays, int totalSamples, BigDecimal overallWinRatePct,
                                BigDecimal overallAvgReturnPct, List<AnalyticsGroupView> groups) {
    }

    public record ProposalView(UUID id, String changeType, UUID targetId, String currentValue,
                               String proposedValue, String rationale, String expectedEffect, String risk,
                               BigDecimal confidence, String status, Instant decidedAt, Instant appliedAt,
                               String appliedRef, Instant createdAt) {
    }

    public record IterationView(UUID id, String title, Instant scopeFrom, Instant scopeTo, String triggerType,
                                String status, int sampleCount, String note, String metricsBaseline,
                                String metricsFollowup, String llmDiagnosis, String llmRetro,
                                Instant appliedAt, Instant followupDueAt, Instant createdAt,
                                List<ProposalView> proposals, List<AdviceView> samples,
                                List<AnalyticsGroupView> baselineByAction,
                                List<AnalyticsGroupView> baselineByPrompt) {
    }

    public record NotificationView(UUID id, UUID adviceId, String channel, String title, String body,
                                   String status, Instant readAt, int retryCount, String lastError,
                                   Instant createdAt) {
    }

    public record NotificationListView(int unread, List<NotificationView> items) {
    }

    public record NotifyChannelView(UUID id, String channelType, String name, String endpointMasked,
                                    boolean hasSecret, boolean enabled, Instant createdAt) {
    }

    public record WebhookTestView(boolean ok, String message) {
    }

    public record AdminUserView(String id, String username, String email, String displayName, boolean enabled,
                                List<String> realmRoles) {
    }

    public record AdminCreateUserView(AdminUserView user, String temporaryPassword) {
    }

    public record AdminResetPasswordView(String temporaryPassword) {
    }
}
