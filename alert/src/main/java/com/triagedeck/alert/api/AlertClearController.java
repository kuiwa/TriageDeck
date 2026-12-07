package com.triagedeck.alert.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;

import com.triagedeck.alert.service.AlertClearService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
public class AlertClearController {

    private final AlertClearService clearService;
    private final TraceIds traceIds;

    public AlertClearController(AlertClearService clearService, TraceIds traceIds) {
        this.clearService = clearService;
        this.traceIds = traceIds;
    }

    @PostMapping("/api/alerts/{id}/clear")
    @RequirePermission(obj = "alert", act = "clear")
    public ResponseEntity<Object> clear(
            @PathVariable UUID id,
            @RequestParam(required = false) String reason) {

        try {
            clearService.clear(id, reason, "MANUAL");
            return ResponseEntity.ok(new AlertClearResponse(true));
        } catch (AlertClearService.AlertAlreadyClearedException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ApiError("ALREADY_CLEARED", Messages.get("error.alreadyCleared"), traceIds.current()));
        } catch (AlertClearService.AlertNotFoundException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(new ApiError("ALERT_NOT_FOUND", Messages.get("error.alertNotFound"), traceIds.current()));
        }
    }
}
