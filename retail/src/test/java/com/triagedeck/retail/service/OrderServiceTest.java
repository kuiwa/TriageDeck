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

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.api.OrderRequests;
import com.triagedeck.retail.domain.RetailEnums;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailFulfillmentRepository;
import com.triagedeck.retail.repo.RetailInventoryRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OrderServiceTest {

    private final RetailOrderRepository orderRepository = mock(RetailOrderRepository.class);
    private final RetailInventoryRepository inventoryRepository = mock(RetailInventoryRepository.class);
    private final RetailFulfillmentRepository fulfillmentRepository = mock(RetailFulfillmentRepository.class);
    private final InventoryService inventoryService = mock(InventoryService.class);
    private final OutboxService outboxService = mock(OutboxService.class);
    private final RetailScopeGuard guard = mock(RetailScopeGuard.class);
    private final OrderService service = new OrderService(orderRepository, inventoryRepository,
            fulfillmentRepository, inventoryService, outboxService, guard);

    private final CurrentActor admin = new CurrentActor("admin", "sub-admin", List.of("admin"));
    private final UUID shopId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID nodeId = UUID.randomUUID();
    private final UUID lineId = UUID.randomUUID();

    @BeforeEach
    void scopeAll() {
        RetailScope scope = new RetailScope(RetailScopeType.ALL, null, null);
        when(guard.resolve("sub-admin", admin.roles())).thenReturn(scope);
        when(guard.isAll(scope)).thenReturn(true);
    }

    @Test
    void should_insert_new_order_with_lines() {
        when(orderRepository.insertOrderIfAbsent(any(), eq("JD"), eq(shopId), eq("EXT-1"), eq("张三"), eq("成都")))
                .thenReturn(true);
        when(orderRepository.findOrder(any())).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.findLines(any())).thenReturn(List.of());

        var result = service.ingest(admin, new OrderRequests.IngestRequest(
                RetailEnums.Channel.JD, shopId, "EXT-1",
                List.of(new OrderRequests.LineRequest("EXT-SKU", 2)), "张三", "成都"));

        assertThat(result.created()).isTrue();
        verify(orderRepository).insertLine(any(), any(), eq(1), eq("EXT-SKU"), eq(2));
    }

    @Test
    void should_return_existing_order_when_duplicate_ingest() {
        when(orderRepository.insertOrderIfAbsent(any(), any(), any(), any(), any(), any())).thenReturn(false);
        when(orderRepository.findByExternal("JD", shopId, "EXT-1")).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.findLines(orderId)).thenReturn(List.of());

        var result = service.ingest(admin, new OrderRequests.IngestRequest(
                RetailEnums.Channel.JD, shopId, "EXT-1",
                List.of(new OrderRequests.LineRequest("EXT-SKU", 2)), "张三", "成都"));

        assertThat(result.created()).isFalse();
        verify(orderRepository, never()).insertLine(any(), any(), anyInt(), any(), anyInt());
    }

    @Test
    void should_reject_approve_when_sku_unmapped() {
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.findLines(orderId)).thenReturn(List.of(line()));
        when(orderRepository.activeMapping("JD", shopId, "EXT-SKU")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.approve(admin, orderId))
                .isInstanceOfSatisfying(RetailException.class, e -> {
                    assertThat(e.code()).isEqualTo("RETAIL_SKU_UNMAPPED");
                    assertThat(e.status().value()).isEqualTo(422);
                });
        verify(orderRepository, never()).transition(any(), any(), any(), any());
    }

    @Test
    void should_reject_approve_when_no_factory_stock() {
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.findLines(orderId)).thenReturn(List.of(line()));
        when(orderRepository.activeMapping("JD", shopId, "EXT-SKU")).thenReturn(Optional.of("ERP-1"));
        when(inventoryRepository.factoryNodeIds()).thenReturn(List.of(nodeId));
        when(inventoryService.reserve(any(), eq(nodeId), eq("ERP-1"), eq("sub-admin"), eq("EXT-1"))).thenReturn(false);

        assertThatThrownBy(() -> service.approve(admin, orderId))
                .isInstanceOfSatisfying(RetailException.class, e -> {
                    assertThat(e.code()).isEqualTo("RETAIL_INSUFFICIENT_STOCK");
                    assertThat(e.status().value()).isEqualTo(409);
                });
    }

    @Test
    void should_approve_allocate_and_create_fulfillment() {
        when(orderRepository.findOrder(orderId)).thenReturn(
                Optional.of(order("PENDING_REVIEW")), Optional.of(order("ALLOCATED")));
        RetailRecords.OrderLine allocated = new RetailRecords.OrderLine(
                lineId, orderId, 1, "EXT-SKU", "ERP-1", 2, nodeId, Instant.now());
        when(orderRepository.findLines(orderId)).thenReturn(List.of(line()), List.of(allocated));
        when(orderRepository.activeMapping("JD", shopId, "EXT-SKU")).thenReturn(Optional.of("ERP-1"));
        when(inventoryRepository.factoryNodeIds()).thenReturn(List.of(nodeId));
        when(inventoryService.reserve(any(), eq(nodeId), eq("ERP-1"), eq("sub-admin"), eq("EXT-1"))).thenReturn(true);
        when(orderRepository.transition(orderId, "PENDING_REVIEW", "ALLOCATED", null)).thenReturn(1);

        var result = service.approve(admin, orderId);

        assertThat(result.status()).isEqualTo("ALLOCATED");
        verify(orderRepository).assignLine(lineId, "ERP-1", nodeId);
        verify(fulfillmentRepository).insertOutbound(any(), any(), eq(orderId), eq(nodeId));
        verify(fulfillmentRepository).insertDelivery(any());
        verify(outboxService).enqueue(eq("ORDER"), eq(orderId), eq("ORDER_ALLOCATED"), any());
    }

    @Test
    void should_cancel_pending_order_without_releasing_reservations() {
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.transition(orderId, "PENDING_REVIEW", "CANCELLED", "不要了")).thenReturn(1);
        when(orderRepository.findLines(orderId)).thenReturn(List.of());

        service.cancel(admin, orderId, "不要了");

        verify(inventoryService, never()).releaseReservations(any(), any(), any());
        verify(outboxService).enqueue(eq("ORDER"), eq(orderId), eq("ORDER_CANCELLED"), any());
    }

    @Test
    void should_cancel_allocated_order_and_release_reservations() {
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("ALLOCATED")));
        when(orderRepository.transition(orderId, "ALLOCATED", "CANCELLED", null)).thenReturn(1);
        when(orderRepository.findLines(orderId)).thenReturn(List.of());

        service.cancel(admin, orderId, null);

        verify(inventoryService).releaseReservations(orderId, "EXT-1", "sub-admin");
        verify(outboxService).enqueue(eq("ORDER"), eq(orderId), eq("ORDER_CANCELLED"), any());
    }

    @Test
    void should_reject_cancel_after_fulfilling() {
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("FULFILLING")));

        assertThatThrownBy(() -> service.cancel(admin, orderId, null))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_INVALID_STATE_TRANSITION"));
        verify(inventoryService, never()).releaseReservations(any(), any(), any());
    }

    @Test
    void should_mask_buyer_name_in_view() {
        when(guard.visibleNodeIds(any())).thenReturn(null);
        when(orderRepository.findOrder(orderId)).thenReturn(Optional.of(order("PENDING_REVIEW")));
        when(orderRepository.findLines(orderId)).thenReturn(List.of());

        var view = service.get(admin, orderId);

        assertThat(view.buyerName()).isEqualTo("张*");
    }

    private RetailRecords.Order order(String status) {
        return new RetailRecords.Order(orderId, "JD", shopId, "EXT-1", status, "张三", "成都",
                null, Instant.now(), Instant.now());
    }

    private RetailRecords.OrderLine line() {
        return new RetailRecords.OrderLine(lineId, orderId, 1, "EXT-SKU", null, 2, null, Instant.now());
    }
}
