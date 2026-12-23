package com.triagedeck.retail.api;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.retail.domain.RetailException;
import com.triagedeck.retail.service.LocalErpAdapter;
import com.triagedeck.retail.service.OrderService;
import com.triagedeck.security.auth.CurrentActor;

import jakarta.validation.Valid;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/retail/sim")
public class SimulationController {

    private final OrderService orderService;
    private final LocalErpAdapter localErpAdapter;
    private final boolean enabled;

    public SimulationController(OrderService orderService, LocalErpAdapter localErpAdapter,
                                @Value("${app.retail.simulation.enabled:true}") boolean enabled) {
        this.orderService = orderService;
        this.localErpAdapter = localErpAdapter;
        this.enabled = enabled;
    }

    @PostMapping("/channel-orders")
    @RequirePermission(obj = "retail", act = "configure")
    public OrderViews.IngestResult simulateOrder(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody OrderRequests.SimIngestRequest request) {
        requireEnabled();
        return orderService.simulate(actor, request);
    }

    @PostMapping("/erp/fail-next")
    @RequirePermission(obj = "retail", act = "configure")
    public ErpViews.FailNextResponse failNext(@RequestBody ErpViews.FailNextRequest request) {
        requireEnabled();
        localErpAdapter.failNext(request.count());
        return new ErpViews.FailNextResponse(localErpAdapter.failuresRemaining());
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new RetailException("RETAIL_SIMULATION_DISABLED", "模拟入口已关闭", HttpStatus.NOT_FOUND);
        }
    }
}
