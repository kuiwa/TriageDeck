package com.triagedeck.retail.api;

import java.util.UUID;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.InventoryService;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @GetMapping("/balances")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<InventoryViews.BalanceView> balances(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) UUID nodeId,
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return inventoryService.balances(actor, nodeId, skuCode, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/ledger")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<InventoryViews.LedgerView> ledger(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) UUID nodeId,
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return inventoryService.ledger(actor, nodeId, skuCode, bizType, Paging.page(page), Paging.size(size));
    }

    @PostMapping("/inbound")
    @RequirePermission(obj = "retail", act = "store_operate")
    public InventoryViews.InventoryChangeResponse inbound(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody InventoryRequests.InboundRequest request) {
        return inventoryService.inbound(actor, request);
    }

    @PostMapping("/adjust")
    @RequirePermission(obj = "retail", act = "store_operate")
    public InventoryViews.InventoryChangeResponse adjust(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody InventoryRequests.AdjustRequest request) {
        return inventoryService.adjust(actor, request);
    }
}
