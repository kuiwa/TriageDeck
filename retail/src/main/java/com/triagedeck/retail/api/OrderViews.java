package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

public final class OrderViews {

    private OrderViews() {
    }

    public record OrderLineView(UUID id, int lineNo, String externalSku, String erpSkuCode,
                                int qty, UUID allocatedNodeId) {
        public static OrderLineView from(RetailRecords.OrderLine l) {
            return new OrderLineView(l.id(), l.lineNo(), l.externalSku(), l.erpSkuCode(),
                    l.qty(), l.allocatedNodeId());
        }
    }

    public record OrderView(UUID id, String channel, UUID shopId, String externalOrderNo, String status,
                            String buyerName, String receiverRegion, String cancelReason,
                            Instant createdAt, Instant updatedAt, List<OrderLineView> lines) {
        public static OrderView from(RetailRecords.Order o, List<RetailRecords.OrderLine> lines) {
            return new OrderView(o.id(), o.channel(), o.shopId(), o.externalOrderNo(), o.status(),
                    maskBuyer(o.buyerName()), o.receiverRegion(), o.cancelReason(),
                    o.createdAt(), o.updatedAt(), lines.stream().map(OrderLineView::from).toList());
        }
    }

    public record IngestResult(OrderView order, boolean created) {
    }

    static String maskBuyer(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        if (name.length() == 1) {
            return "*";
        }
        if (name.length() == 2) {
            return name.charAt(0) + "*";
        }
        return name.charAt(0) + "**" + name.charAt(name.length() - 1);
    }
}
