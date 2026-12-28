package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.WatchlistService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest/watchlist")
public class WatchlistController {

    private final WatchlistService watchlistService;

    public WatchlistController(WatchlistService watchlistService) {
        this.watchlistService = watchlistService;
    }

    @GetMapping
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.WatchItemView> list(@AuthenticationPrincipal CurrentActor actor) {
        return watchlistService.list(actor.subject());
    }

    @PostMapping
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.WatchItemView add(@AuthenticationPrincipal CurrentActor actor,
                                         @RequestBody InvestRequests.WatchlistAdd request) {
        return watchlistService.add(actor.subject(), request);
    }

    @PatchMapping("/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public void reorder(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id,
                        @RequestBody InvestRequests.WatchlistPatch request) {
        watchlistService.reorder(actor.subject(), id, request == null ? null : request.sortOrder());
    }

    @DeleteMapping("/{id}")
    @RequirePermission(obj = "invest", act = "write")
    public void delete(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        watchlistService.delete(actor.subject(), id);
    }
}
