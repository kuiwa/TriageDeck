package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * 全题集移除/保留开关（ADR-0085）：只持久化被移除的题目或块 ID，
 * 不删除原始 OCR 内容，可随时恢复。
 */
public record LearnExamDocumentRemovedRequest(
        @NotNull UUID targetId,
        @NotNull Boolean removed) {
}
