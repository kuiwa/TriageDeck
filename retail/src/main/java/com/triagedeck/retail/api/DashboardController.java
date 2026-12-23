package com.triagedeck.retail.api;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.service.DashboardService;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/summary")
    @RequirePermission(obj = "retail", act = "read")
    public DashboardViews.SummaryView summary(@AuthenticationPrincipal CurrentActor actor) {
        return dashboardService.summary(actor);
    }
}
