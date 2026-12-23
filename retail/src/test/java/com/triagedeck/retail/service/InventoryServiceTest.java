package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.retail.api.InventoryRequests;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailInventoryRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.junit.jupiter.api.Test;

class InventoryServiceTest {

    private final RetailInventoryRepository repository = mock(RetailInventoryRepository.class);
    private final RetailScopeGuard guard = mock(RetailScopeGuard.class);
    private final TraceIds traceIds = mock(TraceIds.class);
    private final InventoryService service = new InventoryService(repository, guard, traceIds);

    private final CurrentActor dealer = new CurrentActor("dealer-a", "sub-dealer", List.of("retail-dealer"));

    @Test
    void should_inbound_visible_node_and_write_ledger() {
        UUID nodeId = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.NODE, null, nodeId);
        when(guard.resolve("sub-dealer", dealer.roles())).thenReturn(scope);
        when(guard.isAll(scope)).thenReturn(false);
        when(repository.addOnHand(nodeId, "SKU-1", 5)).thenReturn(1);
        when(traceIds.current()).thenReturn("t-1");
        when(repository.findBalance(nodeId, "SKU-1")).thenReturn(Optional.of(
                new RetailRecords.Balance(UUID.randomUUID(), nodeId, "SKU-1", 5, 0, null)));

        var response = service.inbound(dealer, new InventoryRequests.InboundRequest(nodeId, "SKU-1", 5, null));

        assertThat(response.balance().onHand()).isEqualTo(5);
        assertThat(response.ledgerId()).isNotNull();
        verify(guard, org.mockito.Mockito.atLeastOnce()).requireCanSeeNode(scope, nodeId);
        verify(repository).insertLedger(eq(nodeId), eq("SKU-1"), eq("INBOUND"), anyString(), eq(5),
                eq(5), eq(0), eq("sub-dealer"), eq("t-1"));
    }

    @Test
    void should_reject_inbound_when_node_out_of_scope() {
        UUID nodeId = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.DEALER, UUID.randomUUID(), null);
        when(guard.resolve("sub-dealer", dealer.roles())).thenReturn(scope);
        org.mockito.Mockito.doThrow(new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "无权", org.springframework.http.HttpStatus.FORBIDDEN))
                .when(guard).requireCanSeeNode(scope, nodeId);

        assertThatThrownBy(() -> service.inbound(dealer, new InventoryRequests.InboundRequest(nodeId, "SKU-1", 5, null)))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_DATA_SCOPE_FORBIDDEN"));
        verify(repository, never()).addOnHand(any(), any(), anyInt());
    }

    @Test
    void should_reject_negative_adjust_for_dealer_scope() {
        UUID nodeId = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.DEALER, UUID.randomUUID(), null);
        when(guard.resolve("sub-dealer", dealer.roles())).thenReturn(scope);
        when(guard.isAll(scope)).thenReturn(false);

        assertThatThrownBy(() -> service.adjust(dealer, new InventoryRequests.AdjustRequest(nodeId, "SKU-1", -1, "x")))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_DATA_SCOPE_FORBIDDEN"));
    }

    @Test
    void should_return_false_when_reserve_insufficient() {
        var line = new RetailRecords.OrderLine(UUID.randomUUID(), UUID.randomUUID(), 1, "EXT", "ERP", 2, null, null);
        when(repository.reserve(UUID.fromString("00000000-0000-0000-0000-000000000001"), "ERP", 2)).thenReturn(0);

        assertThat(service.reserve(line, UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "ERP", "ops", "biz")).isFalse();
        verify(repository, never()).insertReservation(any(), any(), any(), any(), anyInt());
    }

    @Test
    void should_release_all_reserved_reservations() {
        UUID orderId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        RetailRecords.Reservation reservation = new RetailRecords.Reservation(
                UUID.randomUUID(), orderId, UUID.randomUUID(), nodeId, "SKU-1", 2, "RESERVED");
        when(repository.findReservationsByOrder(orderId, "RESERVED")).thenReturn(List.of(reservation));
        when(repository.release(nodeId, "SKU-1", 2)).thenReturn(1);
        when(repository.findBalance(nodeId, "SKU-1")).thenReturn(Optional.of(
                new RetailRecords.Balance(UUID.randomUUID(), nodeId, "SKU-1", 5, 0, null)));

        service.releaseReservations(orderId, "EXT-1", "ops");

        verify(repository).updateReservationStatus(reservation.id(), "RESERVED", "RELEASED");
        verify(repository).insertLedger(eq(nodeId), eq("SKU-1"), eq("RELEASE"), eq("EXT-1"), eq(-2),
                eq(5), eq(0), eq("ops"), any());
    }
}
