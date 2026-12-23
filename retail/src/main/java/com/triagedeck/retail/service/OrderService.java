package com.triagedeck.retail.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.triagedeck.platform.audit.Auditable;
import com.triagedeck.retail.api.OrderRequests;
import com.triagedeck.retail.api.OrderViews;
import com.triagedeck.retail.api.PageView;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.repo.RetailFulfillmentRepository;
import com.triagedeck.retail.repo.RetailInventoryRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {

    private final RetailOrderRepository orderRepository;
    private final RetailInventoryRepository inventoryRepository;
    private final RetailFulfillmentRepository fulfillmentRepository;
    private final InventoryService inventoryService;
    private final OutboxService outboxService;
    private final RetailScopeGuard scopeGuard;

    public OrderService(RetailOrderRepository orderRepository,
                        RetailInventoryRepository inventoryRepository,
                        RetailFulfillmentRepository fulfillmentRepository,
                        InventoryService inventoryService,
                        OutboxService outboxService,
                        RetailScopeGuard scopeGuard) {
        this.orderRepository = orderRepository;
        this.inventoryRepository = inventoryRepository;
        this.fulfillmentRepository = fulfillmentRepository;
        this.inventoryService = inventoryService;
        this.outboxService = outboxService;
        this.scopeGuard = scopeGuard;
    }

    @Transactional(readOnly = true)
    public PageView<OrderViews.OrderView> list(CurrentActor actor, String status, String channel, UUID shopId,
                                               int page, int size) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        var visible = scopeGuard.visibleNodeIds(scope);
        var orders = orderRepository.listOrders(visible, status, channel, shopId, size, page * size);
        List<OrderViews.OrderView> views = new ArrayList<>();
        for (RetailRecords.Order order : orders) {
            views.add(OrderViews.OrderView.from(order, orderRepository.findLines(order.id())));
        }
        return new PageView<>(views, orderRepository.countOrders(visible, status, channel, shopId), page, size);
    }

    @Transactional(readOnly = true)
    public OrderViews.OrderView get(CurrentActor actor, UUID orderId) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        RetailRecords.Order order = orderRepository.findOrder(orderId)
                .orElseThrow(() -> new RetailException("RETAIL_ORDER_NOT_FOUND", "订单不存在", HttpStatus.NOT_FOUND));
        List<RetailRecords.OrderLine> lines = orderRepository.findLines(orderId);
        if (scopeGuard.visibleNodeIds(scope) != null) {
            boolean visible = lines.stream().anyMatch(l -> l.allocatedNodeId() != null
                    && scopeGuard.canSeeNode(scope, l.allocatedNodeId()));
            if (!visible) {
                throw new RetailException("RETAIL_ORDER_NOT_FOUND", "订单不存在", HttpStatus.NOT_FOUND);
            }
        }
        return OrderViews.OrderView.from(order, lines);
    }

    @Transactional
    public OrderViews.IngestResult ingest(CurrentActor actor, OrderRequests.IngestRequest request) {
        return ingestInternal(actor, request.channel().name(), request.shopId(),
                request.externalOrderNo(), request.lines(), request.buyerName(), request.receiverRegion());
    }

    @Transactional
    @Auditable(action = "RETAIL_SIMULATION", targetType = "RETAIL_ORDER", targetIdParam = "request")
    public OrderViews.IngestResult simulate(CurrentActor actor, OrderRequests.SimIngestRequest request) {
        String externalNo = request.externalOrderNo() == null || request.externalOrderNo().isBlank()
                ? "SIM-" + UUID.randomUUID() : request.externalOrderNo();
        OrderViews.IngestResult result = ingestInternal(actor, request.channel().name(), request.shopId(),
                externalNo, request.lines(), request.buyerName(), request.receiverRegion());
        if (Boolean.TRUE.equals(request.duplicate())) {
            OrderViews.IngestResult duplicate = ingestInternal(actor, request.channel().name(), request.shopId(),
                    externalNo, request.lines(), request.buyerName(), request.receiverRegion());
            return new OrderViews.IngestResult(duplicate.order(), result.created());
        }
        return result;
    }

    private OrderViews.IngestResult ingestInternal(CurrentActor actor, String channel, UUID shopId,
                                                   String externalOrderNo, List<OrderRequests.LineRequest> lines,
                                                   String buyerName, String receiverRegion) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        if (!scopeGuard.isAll(scope)) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "当前范围不允许接入订单", HttpStatus.FORBIDDEN);
        }
        UUID orderId = UUID.randomUUID();
        boolean created = orderRepository.insertOrderIfAbsent(orderId, channel, shopId, externalOrderNo,
                buyerName, receiverRegion);
        RetailRecords.Order order;
        if (created) {
            int lineNo = 1;
            for (OrderRequests.LineRequest line : lines) {
                orderRepository.insertLine(UUID.randomUUID(), orderId, lineNo++, line.externalSku(), line.qty());
            }
            order = orderRepository.findOrder(orderId).orElseThrow();
        } else {
            order = orderRepository.findByExternal(channel, shopId, externalOrderNo)
                    .orElseThrow(() -> new RetailException("RETAIL_ORDER_NOT_FOUND", "订单不存在", HttpStatus.NOT_FOUND));
        }
        return new OrderViews.IngestResult(OrderViews.OrderView.from(order, orderRepository.findLines(order.id())),
                created);
    }

    @Transactional
    @Auditable(action = "RETAIL_ORDER_APPROVED", targetType = "RETAIL_ORDER", targetIdParam = "orderId")
    public OrderViews.OrderView approve(CurrentActor actor, UUID orderId) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        if (!scopeGuard.isAll(scope)) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "当前范围不允许审核订单", HttpStatus.FORBIDDEN);
        }
        RetailRecords.Order order = orderRepository.findOrder(orderId)
                .orElseThrow(() -> new RetailException("RETAIL_ORDER_NOT_FOUND", "订单不存在", HttpStatus.NOT_FOUND));
        if (!"PENDING_REVIEW".equals(order.status())) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许审核", HttpStatus.CONFLICT);
        }
        List<RetailRecords.OrderLine> lines = orderRepository.findLines(orderId);
        for (RetailRecords.OrderLine line : lines) {
            String erpSku = orderRepository.activeMapping(order.channel(), order.shopId(), line.externalSku())
                    .orElseThrow(() -> new RetailException("RETAIL_SKU_UNMAPPED",
                            "平台 SKU 未映射: " + line.externalSku(), HttpStatus.UNPROCESSABLE_ENTITY));
            UUID nodeId = chooseFactoryNode(line, erpSku, actor.subject(), order.externalOrderNo());
            orderRepository.assignLine(line.id(), erpSku, nodeId);
        }
        if (orderRepository.transition(orderId, "PENDING_REVIEW", "ALLOCATED", null) != 1) {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许审核", HttpStatus.CONFLICT);
        }
        createOutbound(orderId, orderRepository.findLines(orderId));
        outboxService.enqueue("ORDER", orderId, "ORDER_ALLOCATED", orderRepository.findOrder(orderId).orElseThrow());
        return OrderViews.OrderView.from(orderRepository.findOrder(orderId).orElseThrow(),
                orderRepository.findLines(orderId));
    }

    private UUID chooseFactoryNode(RetailRecords.OrderLine line, String erpSku, String operator, String bizNo) {
        for (UUID nodeId : inventoryRepository.factoryNodeIds()) {
            if (inventoryService.reserve(line, nodeId, erpSku, operator, bizNo)) {
                return nodeId;
            }
        }
        throw new RetailException("RETAIL_INSUFFICIENT_STOCK", "可用库存不足: " + erpSku, HttpStatus.CONFLICT);
    }

    private void createOutbound(UUID orderId, List<RetailRecords.OrderLine> lines) {
        UUID nodeId = lines.get(0).allocatedNodeId();
        UUID outboundId = UUID.randomUUID();
        String outboundNo = "OUT-" + orderId.toString().substring(0, 8);
        fulfillmentRepository.insertOutbound(outboundId, outboundNo, orderId, nodeId);
        for (RetailRecords.OrderLine line : lines) {
            fulfillmentRepository.insertOutboundLine(outboundId, line.id(), line.erpSkuCode(), line.qty());
        }
        fulfillmentRepository.insertDelivery(outboundId);
    }

    @Transactional
    @Auditable(action = "RETAIL_ORDER_CANCELLED", targetType = "RETAIL_ORDER", targetIdParam = "orderId")
    public OrderViews.OrderView cancel(CurrentActor actor, UUID orderId, String reason) {
        scopeGuard.resolve(actor.subject(), actor.roles());
        RetailRecords.Order order = orderRepository.findOrder(orderId)
                .orElseThrow(() -> new RetailException("RETAIL_ORDER_NOT_FOUND", "订单不存在", HttpStatus.NOT_FOUND));
        if ("PENDING_REVIEW".equals(order.status())) {
            if (orderRepository.transition(orderId, "PENDING_REVIEW", "CANCELLED", reason) != 1) {
                throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许取消", HttpStatus.CONFLICT);
            }
        } else if ("ALLOCATED".equals(order.status())) {
            inventoryService.releaseReservations(orderId, order.externalOrderNo(), actor.subject());
            if (orderRepository.transition(orderId, "ALLOCATED", "CANCELLED", reason) != 1) {
                throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "订单状态不允许取消", HttpStatus.CONFLICT);
            }
        } else {
            throw new RetailException("RETAIL_INVALID_STATE_TRANSITION", "当前状态不允许取消", HttpStatus.CONFLICT);
        }
        outboxService.enqueue("ORDER", orderId, "ORDER_CANCELLED",
                orderRepository.findOrder(orderId).orElseThrow());
        return OrderViews.OrderView.from(orderRepository.findOrder(orderId).orElseThrow(),
                orderRepository.findLines(orderId));
    }
}
