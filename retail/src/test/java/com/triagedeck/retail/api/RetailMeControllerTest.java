package com.triagedeck.retail.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.domain.RetailScopeType;
import com.triagedeck.retail.service.RetailScopeService;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import org.junit.jupiter.api.Test;

class RetailMeControllerTest {

    @Test
    void should_return_current_actor_scope_and_retail_permissions() {
        RetailScopeService scopeService = mock(RetailScopeService.class);
        PermissionService permissionService = mock(PermissionService.class);
        UUID dealerId = UUID.randomUUID();
        RetailScope scope = new RetailScope(RetailScopeType.DEALER, dealerId, null);
        List<PermissionService.Permission> permissions =
                List.of(new PermissionService.Permission("retail", "read"));
        when(permissionService.permissions(Set.of("retail-dealer"))).thenReturn(permissions);
        when(scopeService.resolve("sub-1", List.of("retail-dealer"))).thenReturn(scope);
        RetailMeController controller = new RetailMeController(scopeService, permissionService);

        RetailMeView view = controller.me(new CurrentActor("dealer-a", "sub-1", List.of("retail-dealer")));

        assertThat(view.userId()).isEqualTo("sub-1");
        assertThat(view.username()).isEqualTo("dealer-a");
        assertThat(view.roles()).containsExactly("retail-dealer");
        assertThat(view.scopeType()).isEqualTo("DEALER");
        assertThat(view.dealerId()).isEqualTo(dealerId);
        assertThat(view.nodeId()).isNull();
        assertThat(view.permissions()).isEqualTo(permissions);
        verify(scopeService).resolve("sub-1", List.of("retail-dealer"));
    }

    @Test
    void should_declare_retail_read_permission_on_me() throws NoSuchMethodException {
        Method method = RetailMeController.class.getMethod("me", CurrentActor.class);

        RequirePermission permission = method.getAnnotation(RequirePermission.class);

        assertThat(permission).isNotNull();
        assertThat(permission.obj()).isEqualTo("retail");
        assertThat(permission.act()).isEqualTo("read");
    }
}
