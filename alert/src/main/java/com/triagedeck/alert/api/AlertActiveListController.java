package com.triagedeck.alert.api;

import com.triagedeck.platform.error.ApiError;

import com.triagedeck.alert.api.port.AlertReadPort;
import com.triagedeck.alert.domain.Severity;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeParseException;

/**
 * 活动告警列表（openapi #1 {@code GET /api/alerts/active}）。
 * 只做 HTTP 参数 -> AlertFilter 的转换；查询由 AlertReadPort 负责。
 */
@RestController
public class AlertActiveListController {

    private static final String BAD_TIME_MESSAGE =
            "时间格式不合法，应为 ISO-8601（如 2026-11-26T14:45:00Z）";

    private final AlertReadPort alertReadPort;
    private final TraceIds traceIds;

    public AlertActiveListController(AlertReadPort alertReadPort, TraceIds traceIds) {
        this.alertReadPort = alertReadPort;
        this.traceIds = traceIds;
    }

    @GetMapping("/api/alerts/active")
    @RequirePermission(obj = "alert", act = "read")
    public ResponseEntity<Object> active(
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String keyword) {

        AlertFilter filter;
        try {
            filter = new AlertFilter(
                    parseSeverity(severity),
                    blankToNull(source),
                    blankToNull(keyword),
                    IsoInput.toInstantOrNull(from),
                    IsoInput.toInstantOrNull(to));
        } catch (DateTimeParseException e) {
            return ResponseEntity.badRequest()
                    .body(new ApiError("VALIDATION_FAILED", BAD_TIME_MESSAGE, traceIds.current()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest()
                    .body(new ApiError("VALIDATION_FAILED",
                            "severity 不合法，取值 CRITICAL/HIGH/MEDIUM/LOW/INFO", traceIds.current()));
        }

        return ResponseEntity.ok(alertReadPort.findAll(filter, page, size));
    }

    private static Severity parseSeverity(String severity) {
        if (severity == null || severity.isBlank()) {
            return null;
        }
        return Severity.valueOf(severity.trim());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
