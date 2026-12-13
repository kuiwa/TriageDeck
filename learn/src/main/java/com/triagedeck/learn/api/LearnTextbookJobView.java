package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.UUID;

/**
 * 教材解析任务（列表项）：进度与失败原因都在这里，供管理员轮询（ADR-0041）。
 * {@code referenceName} 非空表示本次还上传了校对参考 Markdown（ADR-0045 §1）。
 */
public record LearnTextbookJobView(
        UUID id,
        String fileName,
        long byteSize,
        String status,
        int progress,
        String message,
        String referenceName,
        Instant createdAt,
        Instant updatedAt) {
}
