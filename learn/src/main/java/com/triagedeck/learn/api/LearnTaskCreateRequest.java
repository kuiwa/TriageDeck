package com.triagedeck.learn.api;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 创建任务（ADR-0050 / ADR-0051）：unitNo 为单元编号，unitLabel 为「期中/期末/自定义」等标签，
 * 两者都为空表示「未知」。
 */
public record LearnTaskCreateRequest(
        @NotNull UUID childId,
        UUID gradeId,
        @Size(max = 200) String title,
        Integer unitNo,
        @Size(max = 64) String unitLabel,
        LocalDate examDate) {
}
