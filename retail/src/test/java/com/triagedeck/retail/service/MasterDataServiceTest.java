package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.retail.api.MasterDataRequests;
import com.triagedeck.retail.domain.MasterRecords;
import com.triagedeck.retail.domain.RetailEnums;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailMasterRepository;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class MasterDataServiceTest {

    private final RetailMasterRepository repository = mock(RetailMasterRepository.class);
    private final RetailScopeService scopeService = mock(RetailScopeService.class);
    private final MasterDataService service = new MasterDataService(repository, scopeService);

    private void scopeAll() {
        when(scopeService.resolve(any(), any()))
                .thenReturn(new RetailScope(RetailScopeType.ALL, null, null));
    }

    private void scopeDealer(UUID dealerId) {
        when(scopeService.resolve(any(), any()))
                .thenReturn(new RetailScope(RetailScopeType.DEALER, dealerId, null));
    }

    @Test
    void should_list_dealers_for_any_retail_scope() {
        UUID dealerId = UUID.randomUUID();
        scopeDealer(dealerId);
        MasterRecords.Dealer dealer = new MasterRecords.Dealer(
                UUID.randomUUID(), "D1", "华东经销商", "华东", "ACTIVE", Instant.now(), Instant.now());
        when(repository.listDealers()).thenReturn(List.of(dealer));

        assertThat(service.listDealers("u-1", List.of("retail-dealer"))).containsExactly(dealer);
    }

    @Test
    void should_forbid_master_write_for_dealer_scope() {
        scopeDealer(UUID.randomUUID());
        MasterDataRequests.DealerRequest request = new MasterDataRequests.DealerRequest("D2", "新经销商", "华南");

        assertThatThrownBy(() -> service.createDealer("u-dealer", List.of("retail-dealer"), request))
                .isInstanceOfSatisfying(RetailException.class, e -> {
                    assertThat(e.code()).isEqualTo("RETAIL_DATA_SCOPE_FORBIDDEN");
                    assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN);
                });
        verify(repository, never()).insertDealer(any(), any(), any(), any());
    }

    @Test
    void should_create_dealer_when_scope_all() {
        scopeAll();
        when(repository.findDealer(any())).thenReturn(Optional.of(new MasterRecords.Dealer(
                UUID.randomUUID(), "D3", "华北", "华北", "ACTIVE", Instant.now(), Instant.now())));

        var created = service.createDealer("admin", List.of("admin"),
                new MasterDataRequests.DealerRequest("D3", "华北", "华北"));

        assertThat(created.code()).isEqualTo("D3");
        verify(repository).insertDealer(any(), eq("D3"), eq("华北"), eq("华北"));
    }

    @Test
    void should_reject_dealer_store_without_dealer_id() {
        scopeAll();

        assertThatThrownBy(() -> service.createNode("admin", List.of("admin"),
                new MasterDataRequests.NodeRequest(RetailEnums.NodeType.DEALER_STORE, "S1", "店面1", null, "华东")))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_VALIDATION_FAILED"));
    }

    @Test
    void should_reject_node_with_unknown_dealer() {
        scopeAll();
        UUID dealerId = UUID.randomUUID();
        when(repository.dealerExists(dealerId)).thenReturn(false);

        assertThatThrownBy(() -> service.createNode("admin", List.of("admin"),
                new MasterDataRequests.NodeRequest(RetailEnums.NodeType.DEALER_STORE, "S1", "店面1", dealerId, "华东")))
                .isInstanceOfSatisfying(RetailException.class, e -> {
                    assertThat(e.code()).isEqualTo("RETAIL_NOT_FOUND");
                    assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }

    @Test
    void should_create_factory_warehouse_without_dealer() {
        scopeAll();
        when(repository.findNode(any())).thenReturn(Optional.of(new MasterRecords.InventoryNode(
                UUID.randomUUID(), "FACTORY_WAREHOUSE", "WH1", "工厂仓", null, "成都", "ACTIVE",
                Instant.now(), Instant.now())));

        var created = service.createNode("admin", List.of("admin"),
                new MasterDataRequests.NodeRequest(RetailEnums.NodeType.FACTORY_WAREHOUSE, "WH1", "工厂仓", null, "成都"));

        assertThat(created.nodeType()).isEqualTo("FACTORY_WAREHOUSE");
        verify(repository).insertNode(any(), eq("FACTORY_WAREHOUSE"), eq("WH1"), eq("工厂仓"), eq(null), eq("成都"));
    }

    @Test
    void should_reject_mapping_when_shop_missing() {
        scopeAll();
        UUID shopId = UUID.randomUUID();
        when(repository.shopExists(shopId)).thenReturn(false);

        assertThatThrownBy(() -> service.createMapping("admin", List.of("admin"),
                new MasterDataRequests.SkuMappingRequest(RetailEnums.Channel.JD, shopId, "EXT-SKU", "ERP-1")))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_NOT_FOUND"));
        verify(repository, never()).insertMapping(any(), any(), any(), any(), any());
    }

    @Test
    void should_reject_mapping_when_erp_product_missing() {
        scopeAll();
        UUID shopId = UUID.randomUUID();
        when(repository.shopExists(shopId)).thenReturn(true);
        when(repository.productExists("ERP-1")).thenReturn(false);

        assertThatThrownBy(() -> service.createMapping("admin", List.of("admin"),
                new MasterDataRequests.SkuMappingRequest(RetailEnums.Channel.JD, shopId, "EXT-SKU", "ERP-1")))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_NOT_FOUND"));
    }

    @Test
    void should_create_mapping_when_shop_and_product_exist() {
        scopeAll();
        UUID shopId = UUID.randomUUID();
        when(repository.shopExists(shopId)).thenReturn(true);
        when(repository.productExists("ERP-1")).thenReturn(true);
        when(repository.findMapping(any())).thenReturn(Optional.of(new MasterRecords.SkuMapping(
                UUID.randomUUID(), "JD", shopId, "EXT-SKU", "ERP-1", "ACTIVE", Instant.now(), Instant.now())));

        var created = service.createMapping("admin", List.of("admin"),
                new MasterDataRequests.SkuMappingRequest(RetailEnums.Channel.JD, shopId, "EXT-SKU", "ERP-1"));

        assertThat(created.externalSku()).isEqualTo("EXT-SKU");
        verify(repository).insertMapping(any(), eq("JD"), eq(shopId), eq("EXT-SKU"), eq("ERP-1"));
    }
}
