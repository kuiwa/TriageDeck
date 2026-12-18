package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * 人工改判小题错题状态（ADR-0091）：status 为 WRONG/CORRECT/UNSURE，
 * 传 null/空/AUTO 清除人工覆盖并恢复自动判定。
 */
public record LearnExamQuestionStatusRequest(
        @NotNull UUID questionId,
        String status) {
}
