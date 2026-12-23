package com.triagedeck.retail.domain;

import java.time.Instant;
import java.util.UUID;

public final class MasterRecords {

    private MasterRecords() {
    }

    public record Dealer(
            UUID id,
            String code,
            String name,
            String region,
            String status,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record InventoryNode(
            UUID id,
            String nodeType,
            String code,
            String name,
            UUID dealerId,
            String region,
            String status,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record ChannelShop(
            UUID id,
            String channel,
            String externalShopId,
            String name,
            String authStatus,
            String owner,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record SkuMapping(
            UUID id,
            String channel,
            UUID shopId,
            String externalSku,
            String erpSkuCode,
            String status,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record Product(
            UUID id,
            String erpSkuCode,
            String name,
            String spec,
            String unit,
            String status,
            Instant createdAt,
            Instant updatedAt) {
    }

    public record LocalErpProduct(
            UUID id,
            String erpSkuCode,
            String name,
            String spec,
            String unit,
            String status,
            Instant updatedAt) {
    }
}
