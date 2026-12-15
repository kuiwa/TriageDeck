package com.triagedeck.learn.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record LearnStageReportView(
        UUID id,
        UUID childId,
        LocalDate from,
        LocalDate to,
        int taskCount,
        List<LearnStageReportTaskView> tasks,
        String content,
        boolean degraded,
        Instant createdAt) {
}
