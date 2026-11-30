package com.triagedeck.alert.api;

/**
 * 清除告警的响应体（openapi #4 {@code POST /api/alerts/{id}/clear} → {@code {"success": true}}）。
 */
public record AlertClearResponse(boolean success) {
}
