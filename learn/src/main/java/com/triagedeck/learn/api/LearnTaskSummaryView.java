package com.triagedeck.learn.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** 历史列表用：不带图片/标注明细，避免一次拉取过多数据。 */
public record LearnTaskSummaryView(
        UUID id,
        UUID childId,
        UUID gradeId,
        String grade,
        String subject,
        String title,
        String status,
        int progress,
        int imageCount,
        int annotationCount,
        int wrongCount,
        LocalDate examDate,
        boolean deprecated,
        boolean hasSummary,
        Instant createdAt) {
}
