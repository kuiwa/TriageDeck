package com.triagedeck.retail.api;

import java.util.List;
import java.util.UUID;

import com.triagedeck.security.auth.PermissionService;

public record RetailMeView(
        String userId,
        String username,
        List<String> roles,
        String scopeType,
        UUID dealerId,
        UUID nodeId,
        List<PermissionService.Permission> permissions) {
}
