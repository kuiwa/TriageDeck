package com.triagedeck.retail.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.domain.MasterRecords;
import com.triagedeck.retail.service.MasterDataService;
import com.triagedeck.retail.service.ProductSyncService;
import com.triagedeck.security.auth.CurrentActor;

import org.junit.jupiter.api.Test;

class RetailMasterControllerTest {

    private final MasterDataService masterDataService = mock(MasterDataService.class);
    private final ProductSyncService productSyncService = mock(ProductSyncService.class);
    private final RetailMasterController controller = new RetailMasterController(masterDataService, productSyncService);

    @Test
    void should_declare_permissions_on_all_endpoints() throws NoSuchMethodException {
        assertPermission("listDealers", CurrentActor.class, "read");
        assertPermission("createDealer", CurrentActor.class, MasterDataRequests.DealerRequest.class, "configure");
        assertPermission("listNodes", CurrentActor.class, "read");
        assertPermission("createNode", CurrentActor.class, MasterDataRequests.NodeRequest.class, "configure");
        assertPermission("listShops", CurrentActor.class, "read");
        assertPermission("createShop", CurrentActor.class, MasterDataRequests.ShopRequest.class, "configure");
        assertPermission("listMappings", CurrentActor.class, "read");
        assertPermission("createMapping", CurrentActor.class, MasterDataRequests.SkuMappingRequest.class, "write");
        assertPermission("syncProducts", CurrentActor.class, "configure");
        assertPermission("listLocalProducts", CurrentActor.class, "configure");
    }

    @Test
    void should_delegate_list_dealers_to_service() {
        CurrentActor actor = new CurrentActor("admin", "sub-admin", List.of("admin"));
        MasterRecords.Dealer dealer = new MasterRecords.Dealer(
                UUID.randomUUID(), "D1", "华东", "华东", "ACTIVE", Instant.now(), Instant.now());
        when(masterDataService.listDealers("sub-admin", actor.roles())).thenReturn(List.of(dealer));

        List<MasterDataViews.DealerView> views = controller.listDealers(actor);

        assertThat(views).hasSize(1);
        assertThat(views.get(0).code()).isEqualTo("D1");
    }

    private void assertPermission(String methodName, Class<?> arg, String expectedAct) throws NoSuchMethodException {
        assertPermission(methodName, new Class<?>[] {arg}, expectedAct);
    }

    private void assertPermission(String methodName, Class<?> arg1, Class<?> arg2, String expectedAct)
            throws NoSuchMethodException {
        assertPermission(methodName, new Class<?>[] {arg1, arg2}, expectedAct);
    }

    private void assertPermission(String methodName, Class<?>[] args, String expectedAct) throws NoSuchMethodException {
        Method method = RetailMasterController.class.getMethod(methodName, args);
        RequirePermission permission = method.getAnnotation(RequirePermission.class);
        assertThat(permission).as(methodName).isNotNull();
        assertThat(permission.obj()).isEqualTo("retail");
        assertThat(permission.act()).isEqualTo(expectedAct);
    }
}
