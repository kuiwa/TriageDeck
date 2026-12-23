package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

public final class FulfillmentViews {

    private FulfillmentViews() {
    }

    public record OutboundLineView(UUID id, UUID orderLineId, String skuCode, int qty) {
        public static OutboundLineView from(RetailRecords.OutboundLine l) {
            return new OutboundLineView(l.id(), l.orderLineId(), l.skuCode(), l.qty());
        }
    }

    public record OutboundView(UUID id, String outboundNo, UUID orderId, UUID nodeId, String status,
                               String carrier, String trackingNo, Instant shippedAt, Instant createdAt,
                               Instant updatedAt, List<OutboundLineView> lines) {
        public static OutboundView from(RetailRecords.Outbound o, List<RetailRecords.OutboundLine> lines) {
            return new OutboundView(o.id(), o.outboundNo(), o.orderId(), o.nodeId(), o.status(),
                    o.carrier(), o.trackingNo(), o.shippedAt(), o.createdAt(), o.updatedAt(),
                    lines.stream().map(OutboundLineView::from).toList());
        }
    }

    public record DeliveryView(UUID id, UUID outboundId, String status, Instant appointmentAt,
                               Instant deliveredAt, Instant installedAt, Instant signedAt,
                               String exceptionType, String remark, Instant createdAt, Instant updatedAt) {
        public static DeliveryView from(RetailRecords.Delivery d) {
            return new DeliveryView(d.id(), d.outboundId(), d.status(), d.appointmentAt(), d.deliveredAt(),
                    d.installedAt(), d.signedAt(), d.exceptionType(), d.remark(), d.createdAt(), d.updatedAt());
        }
    }
}
