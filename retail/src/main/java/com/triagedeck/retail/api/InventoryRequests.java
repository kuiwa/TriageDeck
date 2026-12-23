package com.triagedeck.retail.api;

import java.util.UUID;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class InventoryRequests {

    private InventoryRequests() {
    }

    public record InboundRequest(
            @NotNull UUID nodeId,
            @NotBlank @Size(max = 64) String skuCode,
            @Min(1) int qty,
            @Size(max = 64) String bizNo) {
    }

    public record AdjustRequest(
            @NotNull UUID nodeId,
            @NotBlank @Size(max = 64) String skuCode,
            int qtyDelta,
            @Size(max = 255) String remark) {
    }
}
