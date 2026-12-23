package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

public final class ErpViews {

    private ErpViews() {
    }

    public record OutboxView(UUID id, String aggregateType, UUID aggregateId, String eventType,
                             String payload, String status, int retryCount, Instant nextRetryAt,
                             String lastError, Instant createdAt, Instant updatedAt) {
        public static OutboxView from(RetailRecords.Outbox o) {
            return new OutboxView(o.id(), o.aggregateType(), o.aggregateId(), o.eventType(), o.payload(),
                    o.status(), o.retryCount(), o.nextRetryAt(), o.lastError(), o.createdAt(), o.updatedAt());
        }
    }

    public record ReceiptView(UUID id, UUID outboxId, String aggregateType, UUID aggregateId,
                              String eventType, String payload, Instant receivedAt) {
        public static ReceiptView from(RetailRecords.ErpReceipt r) {
            return new ReceiptView(r.id(), r.outboxId(), r.aggregateType(), r.aggregateId(), r.eventType(),
                    r.payload(), r.receivedAt());
        }
    }

    public record FailNextRequest(int count) {
    }

    public record FailNextResponse(int failuresRemaining) {
    }
}
