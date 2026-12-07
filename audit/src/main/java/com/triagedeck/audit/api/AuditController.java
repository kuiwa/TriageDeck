package com.triagedeck.audit.api;

import com.triagedeck.audit.domain.AuditEventRow;
import com.triagedeck.audit.service.AuditMaskingService;
import com.triagedeck.audit.service.AuditQueryService;
import com.triagedeck.audit.service.CollectorState;
import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

import static com.triagedeck.audit.domain.AuditDetailSanitizer.sanitize;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditQueryService auditQueryService;
    private final CollectorState collectorState;
    private final TraceIds traceIds;
    private final PermissionService permissionService;
    private final AuditMaskingService auditMaskingService;

    public AuditController(AuditQueryService auditQueryService,
                           CollectorState collectorState,
                           TraceIds traceIds,
                           PermissionService permissionService,
                           AuditMaskingService auditMaskingService) {
        this.auditQueryService = auditQueryService;
        this.collectorState = collectorState;
        this.traceIds = traceIds;
        this.permissionService = permissionService;
        this.auditMaskingService = auditMaskingService;
    }

    @GetMapping("/events")
    @RequirePermission(obj = "audit", act = "read")
    public ResponseEntity<Object> listEvents(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam("from") String from,
            @RequestParam(value = "to", required = false) String toStr,
            @RequestParam(value = "actor", required = false) String actorParam,
            @RequestParam(value = "action", required = false) List<String> actions,
            @RequestParam(value = "outcome", required = false) List<String> outcomes,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {

        Instant fromInstant;
        Instant to;
        try {
            fromInstant = parseInstantTolerant(from);
            to = (toStr != null && !toStr.isBlank()) ? parseInstantTolerant(toStr) : null;
        } catch (DateTimeParseException e) {
            return validationError(Messages.get("error.timeInvalid", "2026-11-21T05:54:00Z"));
        }

        Set<String> roles = actor != null ? Set.copyOf(actor.roles()) : Set.of();
        boolean raw = permissionService.isAllowed(roles, "audit", "read_raw");
        boolean masked = permissionService.isAllowed(roles, "audit", "read_masked");
        if (!raw && !masked) {
            throw new AccessDeniedException("No read_raw or read_masked permission for audit");
        }

        AuditQueryService.AuditEventPage data =
                auditQueryService.list(fromInstant, to, actorParam, actions, outcomes, page, size);

        List<AuditEventRow> rows = raw ? data.rows() : auditMaskingService.mask(data.rows());
        List<AuditEventView> items = rows.stream()
                .map(AuditEventView::from)
                .collect(Collectors.toList());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("items", items);
        response.put("total", data.total());
        response.put("page", page);
        response.put("size", size);
        response.put("eventsCollected", collectorState.isEventsCollected());
        response.put("eventsDisabled", collectorState.isEventsDisabled());
        response.put("collectorLastRunAt",
                collectorState.getCollectorLastRunAt() != null
                        ? collectorState.getCollectorLastRunAt().toString()
                        : null);

        return ResponseEntity.ok(response);
    }

    @GetMapping(value = "/events/export", produces = MediaType.TEXT_PLAIN_VALUE)
    @RequirePermission(obj = "audit", act = "export")
    public void export(
            @RequestParam("from") String from,
            @RequestParam(value = "to", required = false) String toStr,
            @RequestParam(value = "actor", required = false) String actor,
            @RequestParam(value = "action", required = false) List<String> actions,
            @RequestParam(value = "outcome", required = false) List<String> outcomes,
            @RequestParam(value = "format", defaultValue = "csv") String format,
            HttpServletResponse response) throws Exception {

        String traceId = traceIds.current();
        Instant fromInstant;
        Instant to;
        try {
            fromInstant = parseInstantTolerant(from);
            to = (toStr != null && !toStr.isBlank()) ? parseInstantTolerant(toStr) : null;
        } catch (DateTimeParseException e) {
            writeJsonError(response, HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    Messages.get("error.timeInvalid", "2026-11-21T05:54:00Z"), traceId);
            return;
        }

        List<AuditEventRow> items;
        try {
            items = auditQueryService.exportRows(fromInstant, to, actor, actions, outcomes);
        } catch (AuditQueryService.ExportTooLargeException e) {
            writeJsonError(response, HttpStatus.UNPROCESSABLE_ENTITY, "EXPORT_TOO_LARGE",
                    Messages.get("error.auditExportTooLarge", e.limit()), traceId);
            return;
        }

        response.setStatus(HttpStatus.OK.value());
        response.setContentType("text/csv; charset=utf-8");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        String fileName = "audit-" + fromInstant.atZone(ZoneOffset.UTC).toLocalDate()
                + "-" + (to != null ? to.atZone(ZoneOffset.UTC).toLocalDate() : "now") + ".csv";
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");

        response.getOutputStream().write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});

        PrintWriter writer = new PrintWriter(response.getOutputStream(), true, StandardCharsets.UTF_8);
        writer.println(String.join(",",
                Messages.get("audit.csv.header.occurredAt"),
                Messages.get("audit.csv.header.actor"),
                Messages.get("audit.csv.header.actorType"),
                Messages.get("audit.csv.header.action"),
                Messages.get("audit.csv.header.targetType"),
                Messages.get("audit.csv.header.target"),
                Messages.get("audit.csv.header.outcome"),
                Messages.get("audit.csv.header.source"),
                Messages.get("audit.csv.header.clientNet"),
                Messages.get("audit.csv.header.detail")));

        for (AuditEventRow e : items) {
            writer.println(escapeCsv(e.occurredAt().toString()) + ","
                    + escapeCsv(e.actor()) + ","
                    + escapeCsv(e.actorType()) + ","
                    + escapeCsv(e.action()) + ","
                    + escapeCsv(e.targetType()) + ","
                    + escapeCsv(e.targetId() != null ? e.targetId() : "") + ","
                    + escapeCsv(e.outcome()) + ","
                    + escapeCsv(e.source()) + ","
                    + escapeCsv(e.clientNet() != null ? e.clientNet() : "") + ","
                    + escapeCsv(detailToSummary(e.detail())));
        }
        writer.flush();
    }

    private String detailToSummary(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return "";
        }
        Map<String, Object> sanitized = sanitize(detail);
        return sanitized.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + String.valueOf(entry.getValue()))
                .collect(Collectors.joining("; "))
                .replace("\n", " ")
                .replace("\r", " ");
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    /**
     * 容错解析时间：支持完整 ISO instant（...Z）、带偏移（+08:00）、以及
     * datetime-local（无时区，按 UTC 处理）。
     */
    static Instant parseInstantTolerant(String value) {
        if (value == null || value.isBlank()) {
            throw new DateTimeParseException("blank instant", "", 0);
        }
        String v = value.trim();
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException ignored) {
            try {
                return java.time.OffsetDateTime.parse(v).toInstant();
            } catch (DateTimeParseException ignored2) {
                return java.time.LocalDateTime.parse(v)
                        .atZone(ZoneOffset.UTC)
                        .toInstant();
            }
        }
    }

    private ResponseEntity<Object> validationError(String message) {
        return ResponseEntity.badRequest()
                .body(new ApiError("VALIDATION_FAILED", message, traceIds.current()));
    }

    private void writeJsonError(HttpServletResponse response, HttpStatus status,
                                String code, String message, String traceId) throws Exception {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        new com.fasterxml.jackson.databind.ObjectMapper().writeValue(response.getWriter(),
                new ApiError(code, message, traceId));
    }
}
