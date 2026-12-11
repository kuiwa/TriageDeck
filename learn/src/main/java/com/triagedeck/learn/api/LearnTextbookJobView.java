package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.UUID;

/** 教材解析任务（列表项）：进度与失败原因都在这里，供管理员轮询（ADR-0041）。 */
public record LearnTextbookJobView(
        UUID id,
        String fileName,
        long byteSize,
        String status,
        int progress,
        String message,
        Instant createdAt,
        Instant updatedAt) {
}
