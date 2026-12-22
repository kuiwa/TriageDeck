package com.triagedeck.retail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.service.RetailScopeService;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class RetailScopeServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RetailScopeService service = new RetailScopeService(jdbc);

    @Test
    void should_fallback_to_all_for_admin_without_scope_row() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        RetailScope scope = service.resolve("admin-sub", List.of("admin"));

        assertThat(scope.scopeType()).isEqualTo(RetailScopeType.ALL);
        assertThat(scope.dealerId()).isNull();
        assertThat(scope.nodeId()).isNull();
    }

    @Test
    void should_deny_non_admin_without_scope_row() {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of());

        assertThatThrownBy(() -> service.resolve("user-1", List.of("retail-dealer")))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void should_return_dealer_scope_from_row() {
        UUID dealerId = UUID.randomUUID();
        Map<String, Object> row = new HashMap<>();
        row.put("scope_type", "DEALER");
        row.put("dealer_id", dealerId);
        row.put("node_id", null);
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        RetailScope scope = service.resolve("user-1", List.of("retail-dealer"));

        assertThat(scope.scopeType()).isEqualTo(RetailScopeType.DEALER);
        assertThat(scope.dealerId()).isEqualTo(dealerId);
        assertThat(scope.nodeId()).isNull();
    }

    @Test
    void should_return_node_scope_from_row() {
        UUID nodeId = UUID.randomUUID();
        Map<String, Object> row = new HashMap<>();
        row.put("scope_type", "NODE");
        row.put("dealer_id", null);
        row.put("node_id", nodeId);
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        RetailScope scope = service.resolve("warehouse-sub", List.of("retail-warehouse"));

        assertThat(scope.scopeType()).isEqualTo(RetailScopeType.NODE);
        assertThat(scope.dealerId()).isNull();
        assertThat(scope.nodeId()).isEqualTo(nodeId);
    }

    @Test
    void should_return_all_scope_from_row() {
        Map<String, Object> row = new HashMap<>();
        row.put("scope_type", "ALL");
        row.put("dealer_id", null);
        row.put("node_id", null);
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        RetailScope scope = service.resolve("ops-sub", List.of("retail-operator"));

        assertThat(scope.scopeType()).isEqualTo(RetailScopeType.ALL);
    }

    @Test
    void should_fail_when_scope_type_is_unknown() {
        Map<String, Object> row = new HashMap<>();
        row.put("scope_type", "UNKNOWN");
        row.put("dealer_id", null);
        row.put("node_id", null);
        when(jdbc.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(row));

        assertThatThrownBy(() -> service.resolve("user-1", List.of("retail-dealer")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
