package com.triagedeck.retail.api;

import java.util.List;
import java.util.UUID;

import com.triagedeck.retail.domain.RetailEnums;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class OrderRequests {

    private OrderRequests() {
    }

    public record LineRequest(
            @NotBlank @Size(max = 64) String externalSku,
            @Min(1) int qty) {
    }

    public record IngestRequest(
            @NotNull RetailEnums.Channel channel,
            @NotNull UUID shopId,
            @NotBlank @Size(max = 64) String externalOrderNo,
            @NotEmpty @Valid List<LineRequest> lines,
            @Size(max = 64) String buyerName,
            @Size(max = 64) String receiverRegion) {
    }

    public record SimIngestRequest(
            @NotNull RetailEnums.Channel channel,
            @NotNull UUID shopId,
            @Size(max = 64) String externalOrderNo,
            @NotEmpty @Valid List<LineRequest> lines,
            @Size(max = 64) String buyerName,
            @Size(max = 64) String receiverRegion,
            Boolean duplicate) {
    }

    public record CancelRequest(@Size(max = 255) String reason) {
    }
}
