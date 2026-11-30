package com.triagedeck.platform.error;

/**
 * 统一错误 envelope（契约 §0.3）：所有对外错误响应都是 {@code {"code","message","traceId"}}。
 * 各模块共享此类型，不再各自定义同形 record。
 */
public record ApiError(String code, String message, String traceId) {
}
