package com.triagedeck.retail.api;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class FulfillmentRequests {

    private FulfillmentRequests() {
    }

    public enum OutboundAction {
        PICK,
        PACK,
        SHIP
    }

    public enum DeliveryAction {
        APPOINT,
        DELIVER,
        INSTALL,
        SIGN,
        EXCEPTION
    }

    public record AdvanceOutboundRequest(
            OutboundAction action,
            @Size(max = 64) String carrier,
            @Size(max = 128) String trackingNo) {
    }

    public record AdvanceDeliveryRequest(
            DeliveryAction action,
            Instant appointmentAt,
            @Size(max = 32) String exceptionType,
            @Size(max = 255) String remark) {
    }
}
