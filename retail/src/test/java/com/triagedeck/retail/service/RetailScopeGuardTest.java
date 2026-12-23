package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class RetailScopeGuardTest {

    private final RetailScopeService scopeService = mock(RetailScopeService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RetailScopeGuard guard = new RetailScopeGuard(scopeService, jdbc);

    @Test
    void should_see_all_nodes_for_all_scope() {
        RetailScope scope = new RetailScope(RetailScopeType.ALL, null, null);

        assertThat(guard.isAll(scope)).isTrue();
        assertThat(guard.visibleNodeIds(scope)).isNull();
        assertThat(guard.canSeeNode(scope, UUID.randomUUID())).isTrue();
    }

    @Test
    void should_see_only_bound_node_for_node_scope() {
        UUID nodeId = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.NODE, null, nodeId);

        assertThat(guard.visibleNodeIds(scope)).containsExactly(nodeId);
        assertThat(guard.canSeeNode(scope, nodeId)).isTrue();
        assertThat(guard.canSeeNode(scope, UUID.randomUUID())).isFalse();
    }

    @Test
    void should_see_dealer_store_nodes_for_dealer_scope() {
        UUID dealerId = UUID.randomUUID();
        UUID storeA = UUID.randomUUID();
        UUID storeB = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.DEALER, dealerId, null);
        when(jdbc.queryForList(anyString(), eq(UUID.class), eq(dealerId))).thenReturn(List.of(storeA, storeB));

        assertThat(guard.visibleNodeIds(scope)).containsExactly(storeA, storeB);
        assertThat(guard.canSeeNode(scope, storeA)).isTrue();
        assertThat(guard.canSeeNode(scope, UUID.randomUUID())).isFalse();
    }

    @Test
    void should_reject_node_outside_scope() {
        RetailScope scope = new RetailScope(RetailScopeType.NODE, null, UUID.randomUUID());

        assertThatThrownBy(() -> guard.requireCanSeeNode(scope, UUID.randomUUID()))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_DATA_SCOPE_FORBIDDEN"));
    }

    @Test
    void should_resolve_via_scope_service() {
        RetailScope scope = new RetailScope(RetailScopeType.ALL, null, null);
        when(scopeService.resolve("sub", List.of("admin"))).thenReturn(scope);

        assertThat(guard.resolve("sub", List.of("admin"))).isSameAs(scope);
    }
}
