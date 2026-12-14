package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 创建任务（ADR-0050 §2）：unitNo 为试卷上写的单元编号，null 表示「未知」。 */
public record LearnTaskCreateRequest(
        @NotNull UUID childId,
        UUID gradeId,
        @Size(max = 200) String title,
        Integer unitNo) {
}
