package com.triagedeck.invest.api;

import java.util.List;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.triagedeck.invest.service.PortfolioService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

@RestController
@RequestMapping("/api/invest")
public class PortfolioController {

    private final PortfolioService portfolioService;

    public PortfolioController(PortfolioService portfolioService) {
        this.portfolioService = portfolioService;
    }

    @GetMapping("/portfolio")
    @RequirePermission(obj = "invest", act = "read")
    public InvestViews.PortfolioView portfolio(@AuthenticationPrincipal CurrentActor actor) {
        return portfolioService.portfolio(actor.subject());
    }

    @GetMapping("/positions")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.HoldingView> positions(@AuthenticationPrincipal CurrentActor actor) {
        return portfolioService.portfolio(actor.subject()).positions();
    }

    @GetMapping("/trades")
    @RequirePermission(obj = "invest", act = "read")
    public List<InvestViews.TradeView> trades(@AuthenticationPrincipal CurrentActor actor,
                                              @RequestParam(value = "symbol", required = false) String symbol,
                                              @RequestParam(value = "limit", defaultValue = "200") int limit) {
        return portfolioService.listTrades(actor.subject(), symbol, limit);
    }

    @PostMapping("/trades")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.TradeView trade(@AuthenticationPrincipal CurrentActor actor,
                                       @RequestBody InvestRequests.TradeRequest request) {
        return portfolioService.recordTrade(actor.subject(), request);
    }

    @PostMapping("/trades/{id}/reverse")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.TradeView reverse(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return portfolioService.reverseTrade(actor.subject(), id);
    }

    @PostMapping("/positions/adjust")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.TradeView adjust(@AuthenticationPrincipal CurrentActor actor,
                                        @RequestBody InvestRequests.AdjustRequest request) {
        return portfolioService.adjustPosition(actor.subject(), request);
    }

    @PostMapping("/positions/dividend")
    @RequirePermission(obj = "invest", act = "write")
    public InvestViews.TradeView dividend(@AuthenticationPrincipal CurrentActor actor,
                                          @RequestBody InvestRequests.DividendRequest request) {
        return portfolioService.recordDividend(actor.subject(), request);
    }

    @DeleteMapping("/positions/{symbol}")
    @RequirePermission(obj = "invest", act = "write")
    public void remove(@AuthenticationPrincipal CurrentActor actor, @PathVariable String symbol) {
        portfolioService.removePosition(actor.subject(), symbol);
    }
}
