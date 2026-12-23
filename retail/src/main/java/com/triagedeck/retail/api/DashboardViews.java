package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DashboardViews {

    private DashboardViews() {
    }

    public record ShortageView(UUID nodeId, String skuCode, int onHand, int reserved, int available) {
    }

    public record OrderBriefView(UUID id, String channel, String externalOrderNo, String status, Instant createdAt) {
    }

    public record CountView(String label, long total) {
    }

    public record NodeStockView(UUID nodeId, int onHand, int reserved, int available) {
    }

    public record SummaryView(
            long orderTotal,
            long pendingShipment,
            int stockOnHand,
            int stockAvailable,
            List<ShortageView> shortage,
            List<OrderBriefView> overdueOrders,
            List<CountView> byChannel,
            List<NodeStockView> byNode) {
    }
}
