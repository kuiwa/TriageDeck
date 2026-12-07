package com.triagedeck.ai.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;

import com.triagedeck.platform.trace.TraceIds;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 仅处理 AiBriefingController 的错误：404 告警不存在、503 AI 关闭。
 * 必须显式 contentType=application/json，因为该端点 produces text/event-stream。
 */
@RestControllerAdvice(assignableTypes = AiBriefingController.class)
public class AiBriefingExceptionHandler {

    private final TraceIds traceIds;

    public AiBriefingExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @ExceptionHandler(AiBriefingController.AlertNotFoundForBriefingException.class)
    public ResponseEntity<ApiError> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError("ALERT_NOT_FOUND", Messages.get("error.alertNotFound"), traceIds.current()));
    }

    @ExceptionHandler(AiBriefingController.AiBriefingUnavailableException.class)
    public ResponseEntity<ApiError> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError("AI_UNAVAILABLE", Messages.get("error.aiUnavailable"), traceIds.current()));
    }
}