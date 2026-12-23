package com.triagedeck.retail.api;

import java.util.UUID;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.FulfillmentService;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail")
public class FulfillmentController {

    private final FulfillmentService fulfillmentService;

    public FulfillmentController(FulfillmentService fulfillmentService) {
        this.fulfillmentService = fulfillmentService;
    }

    @GetMapping("/outbounds")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<FulfillmentViews.OutboundView> outbounds(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID orderId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return fulfillmentService.outbounds(actor, status, orderId, Paging.page(page), Paging.size(size));
    }

    @PostMapping("/outbounds/{id}/advance")
    @RequirePermission(obj = "retail", act = "fulfill")
    public FulfillmentViews.OutboundView advanceOutbound(
            @AuthenticationPrincipal CurrentActor actor,
            @PathVariable UUID id,
            @Valid @RequestBody FulfillmentRequests.AdvanceOutboundRequest request) {
        return fulfillmentService.advanceOutbound(actor, id, request);
    }

    @GetMapping("/deliveries")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<FulfillmentViews.DeliveryView> deliveries(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return fulfillmentService.deliveries(actor, status, Paging.page(page), Paging.size(size));
    }

    @PostMapping("/deliveries/{id}/advance")
    @RequirePermission(obj = "retail", act = "fulfill")
    public FulfillmentViews.DeliveryView advanceDelivery(
            @AuthenticationPrincipal CurrentActor actor,
            @PathVariable UUID id,
            @Valid @RequestBody FulfillmentRequests.AdvanceDeliveryRequest request) {
        return fulfillmentService.advanceDelivery(actor, id, request);
    }
}
