package com.triagedeck.retail.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.platform.audit.Auditable;
import com.triagedeck.retail.api.FulfillmentRequests;
import com.triagedeck.retail.api.FulfillmentViews;
import com.triagedeck.retail.api.PageView;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.repo.RetailFulfillmentRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FulfillmentService {

    private final RetailFulfillmentRepository repository;
    private final RetailOrderRepository orderRepository;
    private final InventoryService inventoryService;
    private final OutboxService outboxService;
    private final RetailScopeGuard scopeGuard;

    public FulfillmentService(RetailFulfillmentRepository repository,
                              RetailOrderRepository orderRepository,
                              InventoryService inventoryService,
                              OutboxService outboxService,
                              RetailScopeGuard scopeGuard) {
        this.repository = repository;
        this.orderRepository = orderRepository;
        this.inventoryService = inventoryService;
        this.outboxService = outboxService;
        this.scopeGuard = scopeGuard;
    }

    @Transactional(readOnly = true)
    public PageView<FulfillmentViews.OutboundView> outbounds(CurrentActor actor, String status, UUID orderId,
                                                             int page, int size) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        var visible = scopeGuard.visibleNodeIds(scope);
        List<FulfillmentViews.OutboundView> rows = repository
                .findOutbounds(visible, status, orderId, size, page * size).stream()
                .map(o -> FulfillmentViews.OutboundView.from(o, repository.findOutboundLines(o.id())))
                .toList();
        return new PageView<>(rows, repository.countOutbounds(visible, status, orderId), page, size);
    }

    @Transactional
    @Auditable(action = "RETAIL_OUTBOUND_ADVANCED", targetType = "RETAIL_OUTBOUND", targetIdParam = "outboundId")
    public FulfillmentViews.OutboundView advanceOutbound(CurrentActor actor, UUID outboundId,
                                                         FulfillmentRequests.AdvanceOutboundRequest request) {
        if (request.action() == null) {
            throw new RetailException("RETAIL_VALIDATION_FAILED", "缺少 action", HttpStatus.BAD_REQUEST);
        }
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        RetailRecords.Outbound outbound = repository.findOutbound(outboundId)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "出库单不存在", HttpStatus.NOT_FOUND));
        scopeGuard.requireCanSeeNode(scope, outbound.nodeId());
        switch (request.action()) {
            case PICK -> {
                transitionOutbound(outbound, "CREATED", "PICKING", null, null);
                transitionOrder(outbound.orderId(), "ALLOCATED", "FULFILLING");
            }
            case PACK -> transitionOutbound(outbound, "PICKING", "PACKED", null, null);
            case SHIP -> {
                transitionOutbound(outbound, "PACKED", "SHIPPED", request.carrier(), request.trackingNo());
                inventoryService.consumeReservations(outbound.orderId(), outbound.outboundNo(), actor.subject());
                outboxService.enqueue("OUTBOUND", outbound.id(), "OUTBOUND_SHIPPED",
                        repository.findOutbound(outboundId).orElseThrow());
            }
        }
        return FulfillmentViews.OutboundView.from(repository.findOutbound(outboundId).orElseThrow(),
                repository.findOutboundLines(outboundId));
    }

    private void transitionOutbound(RetailRecords.Outbound outbound, String from, String to,
                                    String carrier, String trackingNo) {
        if (!from.equals(outbound.status()) || repository.transitionOutbound(
                outbound.id(), from, to, carrier, trackingNo) != 1) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "出库单状态不允许该操作", HttpStatus.CONFLICT);
        }
    }

    private void transitionOrder(UUID orderId, String from, String to) {
        if (orderRepository.transition(orderId, from, to, null) != 1) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许该操作", HttpStatus.CONFLICT);
        }
    }

    @Transactional(readOnly = true)
    public PageView<FulfillmentViews.DeliveryView> deliveries(CurrentActor actor, String status, int page, int size) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        var visible = scopeGuard.visibleNodeIds(scope);
        return new PageView<>(
                repository.findDeliveries(visible, status, size, page * size).stream()
                        .map(FulfillmentViews.DeliveryView::from).toList(),
                repository.countDeliveries(visible, status), page, size);
    }

    @Transactional
    @Auditable(action = "RETAIL_DELIVERY_ADVANCED", targetType = "RETAIL_DELIVERY", targetIdParam = "deliveryId")
    public FulfillmentViews.DeliveryView advanceDelivery(CurrentActor actor, UUID deliveryId,
                                                         FulfillmentRequests.AdvanceDeliveryRequest request) {
        if (request.action() == null) {
            throw new RetailException("RETAIL_VALIDATION_FAILED", "缺少 action", HttpStatus.BAD_REQUEST);
        }
        scopeGuard.resolve(actor.subject(), actor.roles());
        RetailRecords.Delivery delivery = repository.findDelivery(deliveryId)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "配送单不存在", HttpStatus.NOT_FOUND));
        RetailRecords.Outbound outbound = repository.findOutbound(delivery.outboundId())
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "出库单不存在", HttpStatus.NOT_FOUND));
        if (!"SHIPPED".equals(outbound.status()) && request.action() != FulfillmentRequests.DeliveryAction.EXCEPTION) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "出库未发货前不能推进配送", HttpStatus.CONFLICT);
        }
        switch (request.action()) {
            case APPOINT -> transitionDelivery(delivery, List.of("PENDING_APPOINTMENT"), "APPOINTED",
                    request.appointmentAt(), null, null);
            case DELIVER -> transitionDelivery(delivery, List.of("APPOINTED", "EXCEPTION"), "DELIVERING",
                    null, null, null);
            case INSTALL -> transitionDelivery(delivery, List.of("DELIVERING"), "INSTALLING",
                    null, null, null);
            case SIGN -> {
                transitionDelivery(delivery, List.of("INSTALLING"), "SIGNED", null, null, null);
                if (orderRepository.transition(outbound.orderId(), "FULFILLING", "COMPLETED", null) != 1) {
                    throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许完成", HttpStatus.CONFLICT);
                }
                outboxService.enqueue("ORDER", outbound.orderId(), "ORDER_COMPLETED",
                        orderRepository.findOrder(outbound.orderId()).orElseThrow());
            }
            case EXCEPTION -> transitionDelivery(delivery,
                    List.of("PENDING_APPOINTMENT", "APPOINTED", "DELIVERING", "INSTALLING"), "EXCEPTION",
                    null, request.exceptionType(), request.remark());
        }
        return FulfillmentViews.DeliveryView.from(repository.findDelivery(deliveryId).orElseThrow());
    }

    private void transitionDelivery(RetailRecords.Delivery delivery, List<String> fromStatuses, String toStatus,
                                    java.time.Instant appointmentAt, String exceptionType, String remark) {
        if (!fromStatuses.contains(delivery.status())) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "配送状态不允许该操作", HttpStatus.CONFLICT);
        }
        if (repository.transitionDelivery(delivery.id(), delivery.status(), toStatus,
                appointmentAt, exceptionType, remark) != 1) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "配送状态不允许该操作", HttpStatus.CONFLICT);
        }
    }
}
