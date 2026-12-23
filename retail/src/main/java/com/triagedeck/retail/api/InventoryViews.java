package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailRecords;

public final class InventoryViews {

    private InventoryViews() {
    }

    public record BalanceView(UUID id, UUID nodeId, String skuCode, int onHand, int reserved,
                              int available, Instant updatedAt) {
        public static BalanceView from(RetailRecords.Balance b) {
            return new BalanceView(b.id(), b.nodeId(), b.skuCode(), b.onHand(), b.reserved(),
                    b.available(), b.updatedAt());
        }
    }

    public record LedgerView(UUID id, UUID nodeId, String skuCode, String bizType, String bizNo,
                             int qtyDelta, int onHandAfter, int reservedAfter, String operatorId,
                             Instant occurredAt, String traceId) {
        public static LedgerView from(RetailRecords.Ledger l) {
            return new LedgerView(l.id(), l.nodeId(), l.skuCode(), l.bizType(), l.bizNo(), l.qtyDelta(),
                    l.onHandAfter(), l.reservedAfter(), l.operatorId(), l.occurredAt(), l.traceId());
        }
    }

    public record InventoryChangeResponse(BalanceView balance, UUID ledgerId) {
    }
}
