package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.UUID;

/** 任务识别轮询用轻量状态（ADR-0107）：不返回图片、标注与统计。 */
public record LearnTaskStatusView(
        UUID id,
        String status,
        int progress,
        String errorMessage,
        Instant updatedAt) {
}
