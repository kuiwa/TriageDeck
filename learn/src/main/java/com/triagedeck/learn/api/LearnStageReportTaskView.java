package com.triagedeck.learn.api;

import java.time.LocalDate;
import java.util.UUID;

/** 阶段汇总包含的作业摘要（ADR-0061 #100）。 */
public record LearnStageReportTaskView(
        UUID id,
        String title,
        LocalDate examDate) {
}
