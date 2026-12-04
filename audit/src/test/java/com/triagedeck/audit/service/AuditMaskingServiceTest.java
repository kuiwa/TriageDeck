package com.triagedeck.audit.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.audit.domain.AuditEventRow;

import org.junit.jupiter.api.Test;

class AuditMaskingServiceTest {

    private final AuditMaskingService masking = new AuditMaskingService();

    private static final UUID ID = UUID.fromString("e6947109-0d1c-4464-a20c-d569f26c6272");
    private static final Instant TS = Instant.parse("2026-12-04T02:14:55.526Z");

    private AuditEventRow row() {
        return new AuditEventRow(
                ID, TS, "admin", "USER", "LOGIN", "AUTH",
                "kc:LOGIN:1796350495526:9e9de28d-abcd-ef01-2345-6789abcdef01",
                "SUCCESS", "KEYCLOAK", "10.20.30.40/24", "trace-abc-123-def",
                Map.of(
                        "path", "/api/alerts/{id}/clear",
                        "method", "POST",
                        "clientId", "triagedeck-spa",
                        "reason", "secret operational note",
                        "messageExcerpt", "a".repeat(150),
                        "sessionId", "9e9de28d-abcd-ef01-2345-6789abcdef01",
                        "userId", "83dc16e6-1234-5678-9abc-def012345678",
                        "ipAddress", "117.176.187.85",
                        "debug", "must-not-be-returned",
                        "alert", Map.of(
                                "severity", "CRITICAL",
                                "occurrenceCount", 3,
                                "resourceId", "resource-12345678",
                                "userId", "sensitive-user")
        ));
    }

    @Test
    void should_mask_client_net_and_trace_id_to_null() {
        List<AuditEventRow> views = masking.mask(List.of(row()));
        assertThat(views).hasSize(1);
        AuditEventRow v = views.get(0);
        assertThat(v.clientNet()).isNull();
        assertThat(v.traceId()).isNull();
    }

    @Test
    void should_truncate_target_id() {
        List<AuditEventRow> views = masking.mask(List.of(row()));
        assertThat(views.get(0).targetId()).isEqualTo("kc:LOGIN:…");
    }

    @Test
    void should_remove_sensitive_detail_keys() {
        List<AuditEventRow> views = masking.mask(List.of(row()));
        Map<String, Object> detail = views.get(0).detail();
        assertThat(detail).doesNotContainKeys("sessionId", "userId", "ipAddress");
        assertThat(detail).doesNotContainKey("debug");
        assertThat(detail).containsKeys("path", "method", "clientId", "alert");
        assertThat(detail.get("alert")).isInstanceOf(Map.class);
        Map<?, ?> alertDetail = (Map<?, ?>) detail.get("alert");
        assertThat(alertDetail.containsKey("userId")).isFalse();
        assertThat(alertDetail.get("resourceId")).isEqualTo("resource…");
        assertThat(detail.get("reason")).isNull();
        assertThat((String) detail.get("messageExcerpt")).hasSize(120);
    }

    @Test
    void should_return_empty_list_for_null_or_empty_input() {
        assertThat(masking.mask(null)).isEmpty();
        assertThat(masking.mask(List.of())).isEmpty();
    }

    @Test
    void should_keep_other_fields_unchanged() {
        List<AuditEventRow> views = masking.mask(List.of(row()));
        AuditEventRow v = views.get(0);
        assertThat(v.id()).isEqualTo(ID);
        assertThat(v.occurredAt()).isEqualTo(TS);
        assertThat(v.actor()).isEqualTo("admin");
        assertThat(v.actorType()).isEqualTo("USER");
        assertThat(v.action()).isEqualTo("LOGIN");
        assertThat(v.targetType()).isEqualTo("AUTH");
        assertThat(v.outcome()).isEqualTo("SUCCESS");
        assertThat(v.source()).isEqualTo("KEYCLOAK");
    }

}
