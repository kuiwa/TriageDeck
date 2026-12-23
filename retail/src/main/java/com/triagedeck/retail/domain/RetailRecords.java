package com.triagedeck.retail.domain;

import java.time.Instant;
import java.util.UUID;

public final class RetailRecords {

    private RetailRecords() {
    }

    public record Order(
            UUID id, String channel, UUID shopId, String externalOrderNo, String status,
            String buyerName, String receiverRegion, String cancelReason,
            Instant createdAt, Instant updatedAt) {
    }

    public record OrderLine(
            UUID id, UUID orderId, int lineNo, String externalSku, String erpSkuCode,
            int qty, UUID allocatedNodeId, Instant createdAt) {
    }

    public record OrderDetail(Order order, java.util.List<OrderLine> lines) {
    }

    public record Balance(
            UUID id, UUID nodeId, String skuCode, int onHand, int reserved, Instant updatedAt) {
        public int available() {
            return onHand - reserved;
        }
    }

    public record Ledger(
            UUID id, UUID nodeId, String skuCode, String bizType, String bizNo, int qtyDelta,
            int onHandAfter, int reservedAfter, String operatorId, Instant occurredAt, String traceId) {
    }

    public record Reservation(
            UUID id, UUID orderId, UUID orderLineId, UUID nodeId, String skuCode, int qty, String status) {
    }

    public record Outbound(
            UUID id, String outboundNo, UUID orderId, UUID nodeId, String status,
            String carrier, String trackingNo, Instant shippedAt, Instant createdAt, Instant updatedAt) {
    }

    public record OutboundLine(UUID id, UUID outboundId, UUID orderLineId, String skuCode, int qty) {
    }

    public record Delivery(
            UUID id, UUID outboundId, String status, Instant appointmentAt, Instant deliveredAt,
            Instant installedAt, Instant signedAt, String exceptionType, String remark,
            Instant createdAt, Instant updatedAt) {
    }

    public record Outbox(
            UUID id, String aggregateType, UUID aggregateId, String eventType, String payload,
            String status, int retryCount, Instant nextRetryAt, String lastError,
            Instant createdAt, Instant updatedAt) {
    }

    public record ErpReceipt(
            UUID id, UUID outboxId, String aggregateType, UUID aggregateId, String eventType,
            String payload, Instant receivedAt) {
    }
}
