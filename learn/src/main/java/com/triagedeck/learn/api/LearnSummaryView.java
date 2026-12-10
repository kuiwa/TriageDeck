package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.UUID;

public record LearnSummaryView(
        UUID taskId,
        String content,
        boolean degraded,
        String model,
        Instant createdAt) {
}
