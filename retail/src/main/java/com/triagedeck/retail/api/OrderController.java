package com.triagedeck.retail.api;

import java.util.UUID;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.OrderService;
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
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/channel/orders/ingest")
    @RequirePermission(obj = "retail", act = "ingest")
    public OrderViews.IngestResult ingest(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody OrderRequests.IngestRequest request) {
        return orderService.ingest(actor, request);
    }

    @GetMapping("/orders")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<OrderViews.OrderView> list(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) UUID shopId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return orderService.list(actor, status, channel, shopId, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/orders/{id}")
    @RequirePermission(obj = "retail", act = "read")
    public OrderViews.OrderView detail(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return orderService.get(actor, id);
    }

    @PostMapping("/orders/{id}/approve")
    @RequirePermission(obj = "retail", act = "write")
    public OrderViews.OrderView approve(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return orderService.approve(actor, id);
    }

    @PostMapping("/orders/{id}/cancel")
    @RequirePermission(obj = "retail", act = "write")
    public OrderViews.OrderView cancel(
            @AuthenticationPrincipal CurrentActor actor,
            @PathVariable UUID id,
            @RequestBody(required = false) OrderRequests.CancelRequest request) {
        return orderService.cancel(actor, id, request == null ? null : request.reason());
    }
}
