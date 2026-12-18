package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** 去手写单块恢复/重新清洗（ADR-0095）：restore=true 保留原文，false 重新去手写。 */
public record LearnExamBlockHandwritingRequest(
        @NotNull UUID blockId,
        @NotNull Boolean restore) {
}
