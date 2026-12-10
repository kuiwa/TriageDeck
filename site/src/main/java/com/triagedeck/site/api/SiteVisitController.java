package com.triagedeck.site.api;

import com.triagedeck.site.service.SiteVisitService;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 官网访问计数端点。
 * <p>
 * 这两个端点匿名可访问，因此没有 {@code @RequirePermission}；公开路径必须在
 * {@code SecurityConfig#securityFilterChain} 与 {@code PermissionWebConfig#addInterceptors}
 * 两处同时放行（见 ADR-0034）。
 */
@RestController
public class SiteVisitController {

    private final SiteVisitService siteVisitService;

    public SiteVisitController(SiteVisitService siteVisitService) {
        this.siteVisitService = siteVisitService;
    }

    @PostMapping("/api/site/visits")
    public SiteVisitView record() {
        return siteVisitService.record();
    }

    @GetMapping("/api/site/visits")
    public SiteVisitView current() {
        return siteVisitService.current();
    }
}
