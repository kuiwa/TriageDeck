package com.triagedeck.invest.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;

public final class InvestRequests {

    private InvestRequests() {
    }

    public record WatchlistAdd(String symbol, String name, String type) {
    }

    public record WatchlistPatch(Integer sortOrder) {
    }

    public record TradeRequest(String symbol, String side, BigDecimal quantity, BigDecimal price,
                               BigDecimal fee, Instant tradedAt, String note) {
    }

    public record AdjustRequest(String symbol, BigDecimal targetQuantity, BigDecimal price, String note) {
    }

    public record DividendRequest(String symbol, BigDecimal amount, Instant tradedAt, String note) {
    }

    public record RuleRequest(String symbol, String ruleType, BigDecimal threshold, Boolean enabled,
                              Integer cooldownSeconds, Boolean aiEnabled) {
    }

    public record AiSettingRequest(Boolean enabled, Boolean triggerOnRule, Boolean autoIterationReview,
                                   Boolean dailySummaryEnabled, String dailySummaryTime,
                                   Integer cooldownSeconds, Boolean notifyEnabled, String modelId,
                                   String investmentHorizon, String riskTolerance,
                                   BigDecimal maxSingleWeightPct, BigDecimal maxDrawdownPct,
                                   Integer historyYears) {
    }

    public record PromptPreviewRequest(String symbol, UUID promptVersionId, String systemPrompt,
                                       String userTemplate, String note) {
    }

    public record PromptRequest(String name, String systemPrompt, String userTemplate, String note) {
    }

    public record AnalyzeRequest(String symbol, String note) {
    }

    public record FeedbackRequest(String label, String note) {
    }

    public record IterationCreateRequest(Instant from, Instant to, String note) {
    }

    public record ProposalDecisionRequest(String status, JsonNode proposedValue) {
    }

    public record NotifyChannelRequest(String channelType, String name, String endpoint, String secret,
                                       Boolean enabled) {
    }

    public record AdminCreateUserRequest(String username, String email, String displayName) {
    }
}
