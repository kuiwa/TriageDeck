package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailDashboardRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.junit.jupiter.api.Test;

class DashboardServiceTest {

    private final RetailDashboardRepository repository = mock(RetailDashboardRepository.class);
    private final RetailOrderRepository orderRepository = mock(RetailOrderRepository.class);
    private final RetailScopeGuard guard = mock(RetailScopeGuard.class);
    private final DashboardService service = new DashboardService(repository, orderRepository, guard);

    @Test
    void should_compute_totals_and_scope_filtered_breakdowns() {
        CurrentActor admin = new CurrentActor("admin", "sub-admin", List.of("admin"));
        RetailScope scope = new RetailScope(RetailScopeType.ALL, null, null);
        when(guard.resolve("sub-admin", admin.roles())).thenReturn(scope);
        when(guard.visibleNodeIds(scope)).thenReturn(null);
        when(repository.stockTotals(null)).thenReturn(new int[] {100, 30});
        when(orderRepository.countOrders(null, null, null, null)).thenReturn(7L);
        when(orderRepository.countByStatus(null, "ALLOCATED")).thenReturn(2L);
        when(orderRepository.countByStatus(null, "FULFILLING")).thenReturn(1L);
        when(repository.shortages(null, 10)).thenReturn(List.of(
                new RetailDashboardRepository.ShortageRow(UUID.randomUUID(), "SKU-1", 5, 5)));
        when(orderRepository.overdue(null, "PENDING_REVIEW", 10)).thenReturn(List.of());
        when(repository.byChannel(null)).thenReturn(List.of(
                new RetailDashboardRepository.CountRow("JD", 7)));
        when(repository.byNode(null)).thenReturn(List.of(
                new RetailDashboardRepository.NodeStockRow(UUID.randomUUID(), 100, 30)));

        var summary = service.summary(admin);

        assertThat(summary.orderTotal()).isEqualTo(7);
        assertThat(summary.pendingShipment()).isEqualTo(3);
        assertThat(summary.stockOnHand()).isEqualTo(100);
        assertThat(summary.stockAvailable()).isEqualTo(70);
        assertThat(summary.shortage()).hasSize(1);
        assertThat(summary.shortage().get(0).available()).isZero();
        assertThat(summary.byChannel()).extracting("label").containsExactly("JD");
        assertThat(summary.byNode().get(0).available()).isEqualTo(70);
    }
}
