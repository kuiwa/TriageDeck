package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/** 多题合并为一题（ADR-0074 #142）：按数组顺序，首题为合并后的主题目。 */
public record LearnQuestionMergeRequest(
        @NotEmpty List<@NotNull UUID> annotationIds) {
}
