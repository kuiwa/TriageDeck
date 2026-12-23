package com.triagedeck.retail.api;

import java.time.Instant;
import java.util.UUID;

import com.triagedeck.retail.domain.MasterRecords;

public final class MasterDataViews {

    private MasterDataViews() {
    }

    public record DealerView(UUID id, String code, String name, String region, String status,
                             Instant createdAt, Instant updatedAt) {
        public static DealerView from(MasterRecords.Dealer d) {
            return new DealerView(d.id(), d.code(), d.name(), d.region(), d.status(), d.createdAt(), d.updatedAt());
        }
    }

    public record NodeView(UUID id, String nodeType, String code, String name, UUID dealerId,
                           String region, String status, Instant createdAt, Instant updatedAt) {
        public static NodeView from(MasterRecords.InventoryNode n) {
            return new NodeView(n.id(), n.nodeType(), n.code(), n.name(), n.dealerId(),
                    n.region(), n.status(), n.createdAt(), n.updatedAt());
        }
    }

    public record ShopView(UUID id, String channel, String externalShopId, String name,
                           String authStatus, String owner, Instant createdAt, Instant updatedAt) {
        public static ShopView from(MasterRecords.ChannelShop s) {
            return new ShopView(s.id(), s.channel(), s.externalShopId(), s.name(),
                    s.authStatus(), s.owner(), s.createdAt(), s.updatedAt());
        }
    }

    public record SkuMappingView(UUID id, String channel, UUID shopId, String externalSku,
                                 String erpSkuCode, String status, Instant createdAt, Instant updatedAt) {
        public static SkuMappingView from(MasterRecords.SkuMapping m) {
            return new SkuMappingView(m.id(), m.channel(), m.shopId(), m.externalSku(),
                    m.erpSkuCode(), m.status(), m.createdAt(), m.updatedAt());
        }
    }

    public record LocalErpProductView(UUID id, String erpSkuCode, String name, String spec,
                                      String unit, String status, Instant updatedAt) {
        public static LocalErpProductView from(MasterRecords.LocalErpProduct p) {
            return new LocalErpProductView(p.id(), p.erpSkuCode(), p.name(), p.spec(),
                    p.unit(), p.status(), p.updatedAt());
        }
    }

    public record SyncProductsResponse(int synced, int created, int updated) {
    }
}
