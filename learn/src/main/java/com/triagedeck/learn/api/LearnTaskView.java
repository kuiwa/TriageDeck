package com.triagedeck.learn.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record LearnTaskView(
        UUID id,
        UUID childId,
        UUID gradeId,
        String grade,
        String subject,
        String publisher,
        String edition,
        String title,
        Integer unitNo,
        String unitLabel,
        LocalDate examDate,
        String status,
        int progress,
        int imageCount,
        int analysisCount,
        boolean canReanalyze,
        boolean deprecated,
        String errorMessage,
        String note,
        String recognizePromptExtra,
        String recognizePromptUsed,
        Instant createdAt,
        Instant updatedAt,
        List<LearnImageView> images,
        List<LearnAnnotationView> annotations,
        boolean hasSummary,
        LearnTaskStatsView stats) {
}
