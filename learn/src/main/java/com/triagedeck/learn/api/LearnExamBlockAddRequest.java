package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 向大题资料或小题追加文字块（ADR-0089）。 */
public record LearnExamBlockAddRequest(
        @NotNull UUID containerId,
        UUID afterBlockId,
        @NotBlank String text) {
}
