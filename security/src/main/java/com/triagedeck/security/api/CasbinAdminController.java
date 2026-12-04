package com.triagedeck.security.api;

import java.util.Map;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.PermissionService;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/casbin")
public class CasbinAdminController {

    private final PermissionService permissionService;

    public CasbinAdminController(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    @PostMapping("/reload")
    @RequirePermission(obj = "casbin", act = "reload")
    public Map<String, Object> reload() {
        try {
            permissionService.reload();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Casbin policy reload failed", e);
        }
        return Map.of("reloaded", true, "policySize", permissionService.getPolicySize());
    }
}