package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** 题集拖拽排序（ADR-0074 #142）：按数组顺序写入 sort_order。 */
public record LearnQuestionOrderRequest(
        @NotNull List<@NotNull UUID> annotationIds) {
}
