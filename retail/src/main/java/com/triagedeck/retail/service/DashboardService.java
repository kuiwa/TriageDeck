package com.triagedeck.retail.service;

import java.util.List;

import com.triagedeck.retail.api.DashboardViews;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.repo.RetailDashboardRepository;
import com.triagedeck.retail.repo.RetailOrderRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private final RetailDashboardRepository repository;
    private final RetailOrderRepository orderRepository;
    private final RetailScopeGuard scopeGuard;

    public DashboardService(RetailDashboardRepository repository,
                            RetailOrderRepository orderRepository,
                            RetailScopeGuard scopeGuard) {
        this.repository = repository;
        this.orderRepository = orderRepository;
        this.scopeGuard = scopeGuard;
    }

    @Transactional(readOnly = true)
    public DashboardViews.SummaryView summary(CurrentActor actor) {
        RetailScope scope = scopeGuard.resolve(actor.subject(), actor.roles());
        List<java.util.UUID> visible = scopeGuard.visibleNodeIds(scope);
        int[] totals = repository.stockTotals(visible);
        long orderTotal = orderRepository.countOrders(visible, null, null, null);
        long pendingShipment = orderRepository.countByStatus(visible, "ALLOCATED")
                + orderRepository.countByStatus(visible, "FULFILLING");
        return new DashboardViews.SummaryView(
                orderTotal,
                pendingShipment,
                totals[0],
                totals[0] - totals[1],
                repository.shortages(visible, 10).stream()
                        .map(s -> new DashboardViews.ShortageView(
                                s.nodeId(), s.skuCode(), s.onHand(), s.reserved(), s.available()))
                        .toList(),
                orderRepository.overdue(visible, "PENDING_REVIEW", 10).stream()
                        .map(o -> new DashboardViews.OrderBriefView(
                                o.id(), o.channel(), o.externalOrderNo(), o.status(), o.createdAt()))
                        .toList(),
                repository.byChannel(visible).stream()
                        .map(c -> new DashboardViews.CountView(c.label(), c.total()))
                        .toList(),
                repository.byNode(visible).stream()
                        .map(n -> new DashboardViews.NodeStockView(
                                n.nodeId(), n.onHand(), n.reserved(), n.available()))
                        .toList());
    }
}
