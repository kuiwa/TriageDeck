package com.triagedeck.audit.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.audit.domain.AuditEventRow;
import com.triagedeck.audit.service.AuditMaskingService;
import com.triagedeck.audit.service.AuditQueryService;
import com.triagedeck.audit.service.CollectorState;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;

class AuditControllerTest {

    private final AuditQueryService auditQueryService = mock(AuditQueryService.class);
    private final CollectorState collectorState = mock(CollectorState.class);
    private final TraceIds traceIds = mock(TraceIds.class);
    private final PermissionService permissionService = mock(PermissionService.class);
    private final AuditMaskingService auditMaskingService = new AuditMaskingService();

    private AuditController controller;

    private static final UUID ROW_ID = UUID.fromString("e6947109-0d1c-4464-a20c-d569f26c6272");
    private static final Instant ROW_TS = Instant.parse("2026-12-04T02:14:55.526Z");

    @BeforeEach
    void setUp() {
        controller = new AuditController(
                auditQueryService, collectorState, traceIds, permissionService, auditMaskingService);
        when(auditQueryService.list(any(Instant.class), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20)))
                .thenReturn(new AuditQueryService.AuditEventPage(List.of(rawRow()), 1));
    }

    @Test
    void should_return_raw_for_admin_when_read_raw() {
        when(permissionService.isAllowed(Set.of("admin"), "audit", "read_raw")).thenReturn(true);
        when(permissionService.isAllowed(Set.of("admin"), "audit", "read_masked")).thenReturn(false);

        AuditEventView item = firstItem(listAs(new CurrentActor("admin", "sub-admin", List.of("admin"))));

        assertThat(item.clientNet()).isEqualTo("10.20.30.40/24");
        assertThat(item.traceId()).isEqualTo("trace-abc-123-def");
        assertThat(item.targetId())
                .isEqualTo("kc:LOGIN:1796350495526:9e9de28d-abcd-ef01-2345-6789abcdef01");
    }

    @Test
    void should_return_same_masked_view_for_operator_and_viewer_when_read_masked() {
        CurrentActor operator = new CurrentActor("operator", "sub-operator", List.of("operator"));
        CurrentActor viewer = new CurrentActor("viewer", "sub-viewer", List.of("viewer"));
        when(permissionService.isAllowed(Set.of("operator"), "audit", "read_raw")).thenReturn(false);
        when(permissionService.isAllowed(Set.of("operator"), "audit", "read_masked")).thenReturn(true);
        when(permissionService.isAllowed(Set.of("viewer"), "audit", "read_raw")).thenReturn(false);
        when(permissionService.isAllowed(Set.of("viewer"), "audit", "read_masked")).thenReturn(true);

        ResponseEntity<Object> operatorResponse = listAs(operator);
        ResponseEntity<Object> viewerResponse = listAs(viewer);

        assertThat(operatorResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(firstItem(operatorResponse)).isEqualTo(firstItem(viewerResponse));
        AuditEventView item = firstItem(operatorResponse);
        assertThat(item.clientNet()).isNull();
        assertThat(item.traceId()).isNull();
        assertThat(item.targetId()).isEqualTo("kc:LOGIN:…");
        Map<?, ?> detail = item.detail();
        assertThat(detail.containsKey("ipAddress")).isFalse();
        assertThat(detail.containsKey("sessionId")).isFalse();
        assertThat(detail.containsKey("userId")).isFalse();
    }

    @Test
    void should_deny_before_query_when_no_raw_or_masked_permission() {
        CurrentActor service = new CurrentActor("service", "sub-service", List.of("service"));
        when(permissionService.isAllowed(Set.of("service"), "audit", "read_raw")).thenReturn(false);
        when(permissionService.isAllowed(Set.of("service"), "audit", "read_masked")).thenReturn(false);

        assertThatThrownBy(() -> listAs(service)).isInstanceOf(AccessDeniedException.class);
        verify(auditQueryService, never())
                .list(any(Instant.class), isNull(), isNull(), isNull(), isNull(), eq(0), eq(20));
    }

    private ResponseEntity<Object> listAs(CurrentActor actor) {
        return controller.listEvents(
                actor, "2026-12-01T00:00:00Z", null, null, null, null, 0, 20);
    }

    private AuditEventView firstItem(ResponseEntity<Object> response) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isInstanceOf(Map.class);
        Map<?, ?> body = (Map<?, ?>) response.getBody();
        assertThat(body.get("items")).isInstanceOf(List.class);
        List<?> items = (List<?>) body.get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0)).isInstanceOf(AuditEventView.class);
        return (AuditEventView) items.get(0);
    }

    private AuditEventRow rawRow() {
        return new AuditEventRow(
                ROW_ID, ROW_TS, "admin", "USER", "LOGIN", "AUTH",
                "kc:LOGIN:1796350495526:9e9de28d-abcd-ef01-2345-6789abcdef01",
                "SUCCESS", "KEYCLOAK", "10.20.30.40/24", "trace-abc-123-def",
                Map.of(
                        "path", "/api/alerts/{id}/clear",
                        "method", "POST",
                        "clientId", "triagedeck-spa",
                        "sessionId", "9e9de28d-abcd-ef01-2345-6789abcdef01",
                        "userId", "83dc16e6-1234-5678-9abc-def012345678",
                        "ipAddress", "117.176.187.85")
        );
    }
}
