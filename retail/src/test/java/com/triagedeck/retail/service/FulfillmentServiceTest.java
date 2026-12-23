package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.api.FulfillmentRequests;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailFulfillmentRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FulfillmentServiceTest {

    private final RetailFulfillmentRepository repository = mock(RetailFulfillmentRepository.class);
    private final RetailOrderRepository orderRepository = mock(RetailOrderRepository.class);
    private final InventoryService inventoryService = mock(InventoryService.class);
    private final OutboxService outboxService = mock(OutboxService.class);
    private final RetailScopeGuard guard = mock(RetailScopeGuard.class);
    private final FulfillmentService service = new FulfillmentService(repository, orderRepository,
            inventoryService, outboxService, guard);

    private final CurrentActor warehouse = new CurrentActor("wh", "sub-wh", List.of("retail-warehouse"));
    private final UUID outboundId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID deliveryId = UUID.randomUUID();

    @BeforeEach
    void scopeNode() {
        RetailScope scope = new RetailScope(RetailScopeType.NODE, null, nodeId);
        when(guard.resolve("sub-wh", warehouse.roles())).thenReturn(scope);
    }

    @Test
    void should_move_order_to_fulfilling_on_pick() {
        when(repository.findOutbound(outboundId)).thenReturn(
                Optional.of(outbound("CREATED")), Optional.of(outbound("PICKING")));
        when(repository.transitionOutbound(outboundId, "CREATED", "PICKING", null, null)).thenReturn(1);
        when(orderRepository.transition(orderId, "ALLOCATED", "FULFILLING", null)).thenReturn(1);

        var view = service.advanceOutbound(warehouse, outboundId,
                new FulfillmentRequests.AdvanceOutboundRequest(FulfillmentRequests.OutboundAction.PICK, null, null));

        assertThat(view.status()).isEqualTo("PICKING");
        verify(orderRepository).transition(orderId, "ALLOCATED", "FULFILLING", null);
    }

    @Test
    void should_consume_reservations_and_enqueue_outbox_on_ship() {
        when(repository.findOutbound(outboundId)).thenReturn(
                Optional.of(outbound("PACKED")), Optional.of(outbound("SHIPPED")));
        when(repository.transitionOutbound(outboundId, "PACKED", "SHIPPED", "SF", "TRK-1")).thenReturn(1);
        when(repository.findOutboundLines(outboundId)).thenReturn(List.of());

        var view = service.advanceOutbound(warehouse, outboundId,
                new FulfillmentRequests.AdvanceOutboundRequest(FulfillmentRequests.OutboundAction.SHIP, "SF", "TRK-1"));

        assertThat(view.status()).isEqualTo("SHIPPED");
        verify(inventoryService).consumeReservations(orderId, "OUT-1", "sub-wh");
        verify(outboxService).enqueue(eq("OUTBOUND"), eq(outboundId), eq("OUTBOUND_SHIPPED"), any());
    }

    @Test
    void should_reject_invalid_outbound_transition() {
        when(repository.findOutbound(outboundId)).thenReturn(Optional.of(outbound("CREATED")));

        assertThatThrownBy(() -> service.advanceOutbound(warehouse, outboundId,
                new FulfillmentRequests.AdvanceOutboundRequest(FulfillmentRequests.OutboundAction.SHIP, null, null)))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_INVALID_STATE_TRANSITION"));
        verify(repository, never()).transitionOutbound(any(), any(), any(), any(), any());
    }

    @Test
    void should_reject_delivery_advance_before_shipped() {
        when(repository.findDelivery(deliveryId)).thenReturn(Optional.of(delivery("PENDING_APPOINTMENT")));
        when(repository.findOutbound(outboundId)).thenReturn(Optional.of(outbound("PACKED")));

        assertThatThrownBy(() -> service.advanceDelivery(warehouse, deliveryId,
                new FulfillmentRequests.AdvanceDeliveryRequest(
                        FulfillmentRequests.DeliveryAction.APPOINT, Instant.now(), null, null)))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_INVALID_STATE_TRANSITION"));
    }

    @Test
    void should_complete_order_when_delivery_signed() {
        when(repository.findDelivery(deliveryId)).thenReturn(
                Optional.of(delivery("INSTALLING")), Optional.of(delivery("SIGNED")));
        when(repository.findOutbound(outboundId)).thenReturn(Optional.of(outbound("SHIPPED")));
        when(repository.transitionDelivery(eq(deliveryId), eq("INSTALLING"), eq("SIGNED"), eq(null), eq(null), eq(null)))
                .thenReturn(1);
        when(orderRepository.transition(orderId, "FULFILLING", "COMPLETED", null)).thenReturn(1);
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(new RetailRecords.Order(
                orderId, "JD", UUID.randomUUID(), "EXT-1", "COMPLETED", null, null, null,
                Instant.now(), Instant.now())));

        var view = service.advanceDelivery(warehouse, deliveryId,
                new FulfillmentRequests.AdvanceDeliveryRequest(
                        FulfillmentRequests.DeliveryAction.SIGN, null, null, null));

        assertThat(view.status()).isEqualTo("SIGNED");
        verify(outboxService).enqueue(eq("ORDER"), eq(orderId), eq("ORDER_COMPLETED"), any());
    }

    @Test
    void should_record_exception_without_signing() {
        when(repository.findDelivery(deliveryId)).thenReturn(
                Optional.of(delivery("DELIVERING")), Optional.of(delivery("EXCEPTION")));
        when(repository.findOutbound(outboundId)).thenReturn(Optional.of(outbound("SHIPPED")));
        when(repository.transitionDelivery(deliveryId, "DELIVERING", "EXCEPTION", null, "DAMAGED", "破损"))
                .thenReturn(1);

        var view = service.advanceDelivery(warehouse, deliveryId,
                new FulfillmentRequests.AdvanceDeliveryRequest(
                        FulfillmentRequests.DeliveryAction.EXCEPTION, null, "DAMAGED", "破损"));

        assertThat(view.status()).isEqualTo("EXCEPTION");
        verify(orderRepository, never()).transition(any(), any(), any(), any());
    }

    private RetailRecords.Outbound outbound(String status) {
        return new RetailRecords.Outbound(outboundId, "OUT-1", orderId, nodeId, status, null, null,
                null, Instant.now(), Instant.now());
    }

    private RetailRecords.Delivery delivery(String status) {
        return new RetailRecords.Delivery(deliveryId, outboundId, status, null, null, null, null,
                null, null, Instant.now(), Instant.now());
    }
}
