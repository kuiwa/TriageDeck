package com.triagedeck.retail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import com.triagedeck.retail.api.MasterDataViews;
import com.triagedeck.retail.domain.MasterRecords;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.repo.RetailMasterRepository;

import org.junit.jupiter.api.Test;

class ProductSyncServiceTest {

    private final RetailMasterRepository repository = mock(RetailMasterRepository.class);
    private final RetailScopeService scopeService = mock(RetailScopeService.class);
    private final ProductSyncService service = new ProductSyncService(repository, scopeService);

    @Test
    void should_count_created_and_updated_products() {
        when(scopeService.resolve(any(), any()))
                .thenReturn(new RetailScope(RetailScopeType.ALL, null, null));
        var p1 = new MasterRecords.LocalErpProduct(
                java.util.UUID.randomUUID(), "ERP-1", "沙发", "三人位", "件", "ACTIVE", Instant.now());
        var p2 = new MasterRecords.LocalErpProduct(
                java.util.UUID.randomUUID(), "ERP-2", "餐桌", null, "张", "ACTIVE", Instant.now());
        when(repository.listLocalErpProducts()).thenReturn(List.of(p1, p2));
        when(repository.productExists("ERP-1")).thenReturn(true);
        when(repository.productExists("ERP-2")).thenReturn(false);

        MasterDataViews.SyncProductsResponse response = service.syncProducts("admin", List.of("admin"));

        assertThat(response.synced()).isEqualTo(2);
        assertThat(response.updated()).isEqualTo(1);
        assertThat(response.created()).isEqualTo(1);
        verify(repository).syncProduct(p1);
        verify(repository).syncProduct(p2);
    }

    @Test
    void should_forbid_sync_for_node_scope() {
        when(scopeService.resolve(any(), any()))
                .thenReturn(new RetailScope(RetailScopeType.NODE, null, java.util.UUID.randomUUID()));

        assertThatThrownBy(() -> service.syncProducts("warehouse", List.of("retail-warehouse")))
                .isInstanceOfSatisfying(RetailException.class,
                        e -> assertThat(e.code()).isEqualTo("RETAIL_DATA_SCOPE_FORBIDDEN"));
    }
}
