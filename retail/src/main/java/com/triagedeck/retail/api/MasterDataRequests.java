package com.triagedeck.retail.api;

import java.util.UUID;

import com.triagedeck.retail.domain.RetailEnums;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class MasterDataRequests {

    private MasterDataRequests() {
    }

    public record DealerRequest(
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 128) String name,
            @NotBlank @Size(max = 64) String region) {
    }

    public record NodeRequest(
            @NotNull RetailEnums.NodeType nodeType,
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 128) String name,
            UUID dealerId,
            @NotBlank @Size(max = 64) String region) {
    }

    public record ShopRequest(
            @NotNull RetailEnums.Channel channel,
            @NotBlank @Size(max = 64) String externalShopId,
            @NotBlank @Size(max = 128) String name,
            @NotNull RetailEnums.AuthStatus authStatus,
            @Size(max = 128) String owner) {
    }

    public record SkuMappingRequest(
            @NotNull RetailEnums.Channel channel,
            @NotNull UUID shopId,
            @NotBlank @Size(max = 64) String externalSku,
            @NotBlank @Size(max = 64) String erpSkuCode) {
    }
}
