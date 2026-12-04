package com.triagedeck.security.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Map;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.PermissionService;

import org.junit.jupiter.api.Test;

class CasbinAdminControllerTest {

    @Test
    void should_reload_policy_and_report_size() throws IOException {
        PermissionService permissionService = mock(PermissionService.class);
        when(permissionService.getPolicySize()).thenReturn(23);
        CasbinAdminController controller = new CasbinAdminController(permissionService);

        Map<String, Object> response = controller.reload();

        verify(permissionService).reload();
        assertThat(response).containsEntry("reloaded", true).containsEntry("policySize", 23);
        RequirePermission permission = getReloadPermission();
        assertThat(permission).isNotNull();
        assertThat(permission.obj()).isEqualTo("casbin");
        assertThat(permission.act()).isEqualTo("reload");
    }

    @Test
    void should_surface_reload_failure() throws IOException {
        PermissionService permissionService = mock(PermissionService.class);
        doThrow(new IOException("policy unavailable")).when(permissionService).reload();
        CasbinAdminController controller = new CasbinAdminController(permissionService);

        assertThatThrownBy(controller::reload)
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    private RequirePermission getReloadPermission() {
        try {
            return CasbinAdminController.class.getMethod("reload")
                    .getAnnotation(RequirePermission.class);
        } catch (NoSuchMethodException exception) {
            throw new AssertionError(exception);
        }
    }
}
