package com.triagedeck.learn.api;

import java.time.Instant;
import java.util.UUID;

/**
 * 教材解析任务详情：{@code READY} 时带草稿（结构与导入请求同构），
 * 其它状态 {@code draft} 为 null（ADR-0041）。
 */
public record LearnTextbookJobDetail(
        UUID id,
        String fileName,
        long byteSize,
        String status,
        int progress,
        String message,
        String referenceName,
        Instant createdAt,
        Instant updatedAt,
        LearnTextbookDraft draft) {
}
