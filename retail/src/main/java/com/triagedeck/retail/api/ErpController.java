package com.triagedeck.retail.api;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.OutboxService;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail/erp")
public class ErpController {

    private final OutboxService outboxService;

    public ErpController(OutboxService outboxService) {
        this.outboxService = outboxService;
    }

    @GetMapping("/outbox")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<ErpViews.OutboxView> outbox(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return outboxService.outbox(Paging.page(page), Paging.size(size));
    }

    @GetMapping("/receipts")
    @RequirePermission(obj = "retail", act = "read")
    public PageView<ErpViews.ReceiptView> receipts(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return outboxService.receipts(Paging.page(page), Paging.size(size));
    }
}
