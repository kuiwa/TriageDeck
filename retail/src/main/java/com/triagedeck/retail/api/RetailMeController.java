package com.triagedeck.retail.api;

import java.util.List;
import java.util.Set;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.domain.RetailScope;
import com.triagedeck.retail.service.RetailScopeService;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail")
public class RetailMeController {

    private final RetailScopeService scopeService;
    private final PermissionService permissionService;

    public RetailMeController(RetailScopeService scopeService, PermissionService permissionService) {
        this.scopeService = scopeService;
        this.permissionService = permissionService;
    }

    @GetMapping("/me")
    @RequirePermission(obj = "retail", act = "read")
    public RetailMeView me(@AuthenticationPrincipal CurrentActor actor) {
        RetailScope scope = scopeService.resolve(actor.subject(), actor.roles());
        return new RetailMeView(
                actor.subject(),
                actor.username(),
                actor.roles(),
                scope.scopeType().name(),
                scope.dealerId(),
                scope.nodeId(),
                permissionService.permissions(Set.copyOf(actor.roles())));
    }
}
