package com.triagedeck.retail.service;

import java.util.UUID;

import com.triagedeck.platform.audit.Auditable;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.retail.api.InventoryRequests;
import com.triagedeck.retail.api.InventoryViews;
import com.triagedeck.retail.api.PageView;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailRecords;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.repo.RetailInventoryRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InventoryService {

    private final RetailInventoryRepository repository;
    private final RetailScopeGuard scopeGuard;
    private final TraceIds traceIds;

    public InventoryService(RetailInventoryRepository repository, RetailScopeGuard scopeGuard, TraceIds traceIds) {
        this.repository = repository;
        this.scopeGuard = scopeGuard;
        this.traceIds = traceIds;
    }

    @Transactional(readOnly = true)
    public PageView<InventoryViews.BalanceView> balances(CurrentActor actor, UUID nodeId, String skuCode,
                                                         int page, int size) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        var visible = scopeGuard.visibleNodeIds(scope);
        var rows = repository.findBalances(visible, nodeId, skuCode, size, page * size).stream()
                .map(InventoryViews.BalanceView::from).toList();
        long total = repository.countBalances(visible, nodeId, skuCode);
        return new PageView<>(rows, total, page, size);
    }

    @Transactional(readOnly = true)
    public PageView<InventoryViews.LedgerView> ledger(CurrentActor actor, UUID nodeId, String skuCode,
                                                      String bizType, int page, int size) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        var visible = scopeGuard.visibleNodeIds(scope);
        var rows = repository.findLedger(visible, nodeId, skuCode, bizType, size, page * size).stream()
                .map(InventoryViews.LedgerView::from).toList();
        long total = repository.countLedger(visible, nodeId, skuCode, bizType);
        return new PageView<>(rows, total, page, size);
    }

    @Transactional
    @Auditable(action = "RETAIL_INVENTORY_INBOUND", targetType = "RETAIL_INVENTORY",
            targetIdParam = "request")
    public InventoryViews.InventoryChangeResponse inbound(CurrentActor actor, InventoryRequests.InboundRequest request) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        scopeGuard.requireCanSeeNode(scope, request.nodeId());
        String bizNo = request.bizNo() == null || request.bizNo().isBlank()
                ? "IN-" + UUID.randomUUID() : request.bizNo();
        if (repository.addOnHand(request.nodeId(), request.skuCode(), request.qty()) != 1) {
            throw new RetailException("RETAIL_INSUFFICIENT_STOCK", "库存不足/调整非法", HttpStatus.CONFLICT);
        }
        return recordChange(scope, request.nodeId(), request.skuCode(), "INBOUND", bizNo,
                request.qty(), actor.subject());
    }

    @Transactional
    @Auditable(action = "RETAIL_INVENTORY_ADJUSTED", targetType = "RETAIL_INVENTORY",
            targetIdParam = "request")
    public InventoryViews.InventoryChangeResponse adjust(CurrentActor actor, InventoryRequests.AdjustRequest request) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        scopeGuard.requireCanSeeNode(scope, request.nodeId());
        if (!scopeGuard.isAll(scope) && request.qtyDelta() < 0) {
            throw new RetailException("RETAIL_DATA_SCOPE_FORBIDDEN", "经销商不允许负向库存调整", HttpStatus.FORBIDDEN);
        }
        if (repository.addOnHand(request.nodeId(), request.skuCode(), request.qtyDelta()) != 1) {
            throw new RetailException("RETAIL_INSUFFICIENT_STOCK", "库存不足/调整非法", HttpStatus.CONFLICT);
        }
        String bizNo = "ADJ-" + UUID.randomUUID();
        return recordChange(scope, request.nodeId(), request.skuCode(), "ADJUST", bizNo,
                request.qtyDelta(), actor.subject());
    }

    private InventoryViews.InventoryChangeResponse recordChange(RetailScope scope, UUID nodeId, String skuCode,
                                                                String bizType, String bizNo, int qtyDelta,
                                                                String operator) {
        scopeGuard.requireCanSeeNode(scope, nodeId);
        RetailRecords.Balance balance = repository.findBalance(nodeId, skuCode)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "库存余额不存在", HttpStatus.NOT_FOUND));
        UUID ledgerId = UUID.randomUUID();
        repository.insertLedger(nodeId, skuCode, bizType, bizNo, qtyDelta, balance.onHand(),
                balance.reserved(), operator, traceIds.current());
        return new InventoryViews.InventoryChangeResponse(InventoryViews.BalanceView.from(balance), ledgerId);
    }

    /** 条件更新锁库：可用量足够才扣减，返回是否成功（不抛异常，由调用方决定错误）。 */
    @Transactional
    public boolean reserve(RetailRecords.OrderLine line, UUID nodeId, String skuCode, String operator, String bizNo) {
        if (repository.reserve(nodeId, skuCode, line.qty()) != 1) {
            return false;
        }
        repository.insertReservation(line.orderId(), line.id(), nodeId, skuCode, line.qty());
        recordBalanceLedger(nodeId, skuCode, "RESERVE", bizNo, line.qty(), operator);
        return true;
    }

    @Transactional
    public void releaseReservations(UUID orderId, String bizNo, String operator) {
        for (RetailRecords.Reservation reservation : repository.findReservationsByOrder(orderId, "RESERVED")) {
            if (repository.release(reservation.nodeId(), reservation.skuCode(), reservation.qty()) == 1) {
                repository.updateReservationStatus(reservation.id(), "RESERVED", "RELEASED");
                recordBalanceLedger(reservation.nodeId(), reservation.skuCode(), "RELEASE", bizNo,
                        -reservation.qty(), operator);
            }
        }
    }

    @Transactional
    public void consumeReservations(UUID orderId, String bizNo, String operator) {
        for (RetailRecords.Reservation reservation : repository.findReservationsByOrder(orderId, "RESERVED")) {
            if (repository.consume(reservation.nodeId(), reservation.skuCode(), reservation.qty()) == 1) {
                repository.updateReservationStatus(reservation.id(), "RESERVED", "CONSUMED");
                recordBalanceLedger(reservation.nodeId(), reservation.skuCode(), "CONSUME", bizNo,
                        -reservation.qty(), operator);
            }
        }
    }

    private void recordBalanceLedger(UUID nodeId, String skuCode, String bizType, String bizNo,
                                     int qtyDelta, String operator) {
        RetailRecords.Balance balance = repository.findBalance(nodeId, skuCode)
                .orElseThrow(() -> new RetailException("RETAIL_NOT_FOUND", "库存余额不存在", HttpStatus.NOT_FOUND));
        repository.insertLedger(nodeId, skuCode, bizType, bizNo, qtyDelta, balance.onHand(),
                balance.reserved(), operator, traceIds.current());
    }
}
