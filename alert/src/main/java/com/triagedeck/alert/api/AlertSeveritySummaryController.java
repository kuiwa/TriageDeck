package com.triagedeck.alert.api;

import com.triagedeck.alert.api.port.AlertReadPort;
import com.triagedeck.platform.security.RequirePermission;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 告警按严重级别汇总（openapi #13 {@code GET /api/alerts/severity-summary}）。
 * 只做 HTTP -> AlertReadPort 的转换；查询由 port 负责。
 */
@RestController
public class AlertSeveritySummaryController {

    private final AlertReadPort alertReadPort;

    public AlertSeveritySummaryController(AlertReadPort alertReadPort) {
        this.alertReadPort = alertReadPort;
    }

    @GetMapping("/api/alerts/severity-summary")
    @RequirePermission(obj = "alert", act = "read")
    public ResponseEntity<Object> severitySummary() {
        return ResponseEntity.ok(alertReadPort.findSeveritySummary());
    }
}