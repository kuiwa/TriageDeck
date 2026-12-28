package com.triagedeck.invest.api;

import java.util.List;
import java.util.Set;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.SettingsService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

@RestController
@RequestMapping("/api/invest")
public class InvestMeController {

    private final PermissionService permissionService;
    private final SettingsService settingsService;

    public InvestMeController(PermissionService permissionService, SettingsService settingsService) {
        this.permissionService = permissionService;
        this.settingsService = settingsService;
    }

    @GetMapping("/me")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.MeView me(@AuthenticationPrincipal CurrentActor actor) {
        Set<String> roles = Set.copyOf(actor.roles());
        boolean enabled = roles.contains("invest-user") || roles.contains("invest-admin")
                || roles.contains("admin");
        if (enabled) {
            settingsService.getSetting(actor.subject());
        }
        List<InvestViews.PermissionView> permissions = permissionService.permissions(roles).stream()
                .map(p -> new InvestViews.PermissionView(p.obj(), p.act())).toList();
        return new InvestViews.MeView(actor.subject(), actor.username(), actor.roles(), enabled, permissions);
    }
}
