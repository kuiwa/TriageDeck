package com.triagedeck.retail.api;

import java.util.List;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.MasterDataService;
import com.triagedeck.retail.service.ProductSyncService;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail")
public class RetailMasterController {

    private final MasterDataService masterDataService;
    private final ProductSyncService productSyncService;

    public RetailMasterController(MasterDataService masterDataService, ProductSyncService productSyncService) {
        this.masterDataService = masterDataService;
        this.productSyncService = productSyncService;
    }

    @GetMapping("/dealers")
    @RequirePermission(obj = "retail", act = "read")
    public List<MasterDataViews.DealerView> listDealers(@AuthenticationPrincipal CurrentActor actor) {
        return masterDataService.listDealers(actor.subject(), actor.roles()).stream()
                .map(MasterDataViews.DealerView::from).toList();
    }

    @PostMapping("/dealers")
    @RequirePermission(obj = "retail", act = "configure")
    public MasterDataViews.DealerView createDealer(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody MasterDataRequests.DealerRequest request) {
        return MasterDataViews.DealerView.from(
                masterDataService.createDealer(actor.subject(), actor.roles(), request));
    }

    @GetMapping("/nodes")
    @RequirePermission(obj = "retail", act = "read")
    public List<MasterDataViews.NodeView> listNodes(@AuthenticationPrincipal CurrentActor actor) {
        return masterDataService.listNodes(actor.subject(), actor.roles()).stream()
                .map(MasterDataViews.NodeView::from).toList();
    }

    @PostMapping("/nodes")
    @RequirePermission(obj = "retail", act = "configure")
    public MasterDataViews.NodeView createNode(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody MasterDataRequests.NodeRequest request) {
        return MasterDataViews.NodeView.from(
                masterDataService.createNode(actor.subject(), actor.roles(), request));
    }

    @GetMapping("/shops")
    @RequirePermission(obj = "retail", act = "read")
    public List<MasterDataViews.ShopView> listShops(@AuthenticationPrincipal CurrentActor actor) {
        return masterDataService.listShops(actor.subject(), actor.roles()).stream()
                .map(MasterDataViews.ShopView::from).toList();
    }

    @PostMapping("/shops")
    @RequirePermission(obj = "retail", act = "configure")
    public MasterDataViews.ShopView createShop(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody MasterDataRequests.ShopRequest request) {
        return MasterDataViews.ShopView.from(
                masterDataService.createShop(actor.subject(), actor.roles(), request));
    }

    @GetMapping("/sku-mappings")
    @RequirePermission(obj = "retail", act = "read")
    public List<MasterDataViews.SkuMappingView> listMappings(@AuthenticationPrincipal CurrentActor actor) {
        return masterDataService.listMappings(actor.subject(), actor.roles()).stream()
                .map(MasterDataViews.SkuMappingView::from).toList();
    }

    @PostMapping("/sku-mappings")
    @RequirePermission(obj = "retail", act = "write")
    public MasterDataViews.SkuMappingView createMapping(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody MasterDataRequests.SkuMappingRequest request) {
        return MasterDataViews.SkuMappingView.from(
                masterDataService.createMapping(actor.subject(), actor.roles(), request));
    }

    @PostMapping("/erp/mock/sync-products")
    @RequirePermission(obj = "retail", act = "configure")
    public MasterDataViews.SyncProductsResponse syncProducts(@AuthenticationPrincipal CurrentActor actor) {
        return productSyncService.syncProducts(actor.subject(), actor.roles());
    }

    @GetMapping("/local-erp/products")
    @RequirePermission(obj = "retail", act = "configure")
    public List<MasterDataViews.LocalErpProductView> listLocalProducts(@AuthenticationPrincipal CurrentActor actor) {
        return productSyncService.listLocalProducts(actor.subject(), actor.roles()).stream()
                .map(MasterDataViews.LocalErpProductView::from).toList();
    }
}
