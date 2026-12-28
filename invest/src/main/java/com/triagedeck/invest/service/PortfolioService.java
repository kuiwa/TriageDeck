package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.QuoteCollector;
import com.triagedeck.invest.market.Symbols;
import com.triagedeck.invest.provider.Quote;
import com.triagedeck.invest.repo.PortfolioRepository;

@Service
public class PortfolioService {

    private final PortfolioRepository repository;
    private final QuoteCollector quoteCollector;

    public PortfolioService(PortfolioRepository repository, QuoteCollector quoteCollector) {
        this.repository = repository;
        this.quoteCollector = quoteCollector;
    }

    @Transactional
    public InvestViews.TradeView recordTrade(String ownerId, InvestRequests.TradeRequest request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        String symbol = Symbols.normalize(request.symbol());
        String side = request.side() == null ? "" : request.side().trim().toUpperCase();
        if (!"BUY".equals(side) && !"SELL".equals(side)) {
            throw InvestException.validation("流水方向只能是 BUY 或 SELL；调整数量请使用持仓调整");
        }
        BigDecimal quantity = request.quantity();
        BigDecimal price = request.price() == null ? BigDecimal.ZERO : request.price();
        BigDecimal fee = request.fee() == null ? BigDecimal.ZERO : request.fee();
        Instant tradedAt = request.tradedAt() == null ? Instant.now() : request.tradedAt();
        InvestRecords.Position position = currentPosition(ownerId, symbol);
        PortfolioCalculator.Calc current = new PortfolioCalculator.Calc(position.quantity(),
                position.avgCost(), position.realizedPnl());
        PortfolioCalculator.Calc next = "BUY".equals(side)
                ? PortfolioCalculator.buy(current, quantity, price, fee)
                : PortfolioCalculator.sell(current, quantity, price, fee);
        InvestRecords.Trade trade = repository.insertTrade(ownerId, symbol, side, quantity, price, fee,
                tradedAt, safeNote(request.note()), null, position.quantity(), next.quantity());
        repository.upsertPosition(ownerId, symbol, next.quantity(), next.avgCost(), next.realizedPnl());
        return toTradeView(trade, false);
    }

    @Transactional
    public InvestViews.TradeView adjustPosition(String ownerId, InvestRequests.AdjustRequest request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        String symbol = Symbols.normalize(request.symbol());
        BigDecimal target = request.targetQuantity();
        InvestRecords.Position position = currentPosition(ownerId, symbol);
        PortfolioCalculator.Calc current = new PortfolioCalculator.Calc(position.quantity(),
                position.avgCost(), position.realizedPnl());
        PortfolioCalculator.Calc next = PortfolioCalculator.adjust(current, target, request.price());
        BigDecimal delta = target.subtract(position.quantity()).abs();
        BigDecimal price = request.price() == null ? position.avgCost() : request.price();
        InvestRecords.Trade trade = repository.insertTrade(ownerId, symbol, "ADJUST", delta, price,
                BigDecimal.ZERO, Instant.now(), safeNote(request.note()), null, position.quantity(),
                next.quantity());
        repository.upsertPosition(ownerId, symbol, next.quantity(), next.avgCost(), next.realizedPnl());
        return toTradeView(trade, false);
    }

    /** 记录持仓分红：数量与成本不变，分红金额计入已实现盈亏。 */
    @Transactional
    public InvestViews.TradeView recordDividend(String ownerId, InvestRequests.DividendRequest request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        String symbol = Symbols.normalize(request.symbol());
        BigDecimal amount = request.amount();
        InvestRecords.Position position = currentPosition(ownerId, symbol);
        if (position.quantity().signum() <= 0) {
            throw InvestException.validation("当前没有持仓，无法记录分红");
        }
        PortfolioCalculator.Calc current = new PortfolioCalculator.Calc(position.quantity(),
                position.avgCost(), position.realizedPnl());
        PortfolioCalculator.Calc next = PortfolioCalculator.dividend(current, amount);
        BigDecimal perShare = amount.divide(position.quantity(), 4, RoundingMode.HALF_UP);
        Instant tradedAt = request.tradedAt() == null ? Instant.now() : request.tradedAt();
        InvestRecords.Trade trade = repository.insertTrade(ownerId, symbol, "DIVIDEND",
                position.quantity(), perShare, BigDecimal.ZERO, tradedAt, safeNote(request.note()),
                null, position.quantity(), position.quantity());
        repository.upsertPosition(ownerId, symbol, next.quantity(), next.avgCost(), next.realizedPnl());
        return toTradeView(trade, false);
    }

    @Transactional
    public void removePosition(String ownerId, String rawSymbol) {
        String symbol = Symbols.normalize(rawSymbol);
        InvestRecords.Position position = currentPosition(ownerId, symbol);
        if (position.quantity().signum() == 0) {
            throw InvestException.notFound("当前没有持仓");
        }
        PortfolioCalculator.Calc current = new PortfolioCalculator.Calc(position.quantity(),
                position.avgCost(), position.realizedPnl());
        PortfolioCalculator.Calc next = PortfolioCalculator.adjust(current, BigDecimal.ZERO, BigDecimal.ZERO);
        repository.insertTrade(ownerId, symbol, "ADJUST", position.quantity(), position.avgCost(),
                BigDecimal.ZERO, Instant.now(), "移除持仓（清仓归零）", null, position.quantity(),
                BigDecimal.ZERO);
        repository.upsertPosition(ownerId, symbol, next.quantity(), next.avgCost(), next.realizedPnl());
    }

    @Transactional
    public InvestViews.TradeView reverseTrade(String ownerId, UUID tradeId) {
        InvestRecords.Trade original = repository.findTrade(ownerId, tradeId)
                .orElseThrow(() -> InvestException.notFound("流水不存在"));
        if (repository.hasReverse(ownerId, tradeId)) {
            throw InvestException.conflict("该流水已撤销");
        }
        String symbol = original.symbol();
        InvestRecords.Position position = currentPosition(ownerId, symbol);
        PortfolioCalculator.Calc current = new PortfolioCalculator.Calc(position.quantity(),
                position.avgCost(), position.realizedPnl());
        PortfolioCalculator.Calc next;
        InvestRecords.Trade compensation;
        if ("ADJUST".equals(original.side())) {
            BigDecimal target = original.quantityBefore() == null
                    ? position.quantity() : original.quantityBefore();
            if (target.compareTo(position.quantity()) == 0) {
                throw InvestException.conflict("后续流水已改变持仓，无法撤销该调整");
            }
            next = PortfolioCalculator.adjust(current, target, original.price());
            BigDecimal delta = target.subtract(position.quantity()).abs();
            compensation = repository.insertTrade(ownerId, symbol, "ADJUST", delta, original.price(),
                    BigDecimal.ZERO, Instant.now(), "撤销调整 #" + original.id(), original.id(),
                    position.quantity(), target);
        } else if ("DIVIDEND".equals(original.side())) {
            BigDecimal cash = original.quantity().multiply(original.price());
            next = PortfolioCalculator.reverseDividend(current, cash);
            compensation = repository.insertTrade(ownerId, symbol, "DIVIDEND", original.quantity(),
                    original.price(), BigDecimal.ZERO, Instant.now(), "撤销分红 #" + original.id(),
                    original.id(), position.quantity(), next.quantity());
        } else if ("BUY".equals(original.side())) {
            next = PortfolioCalculator.sell(current, original.quantity(), original.price(), BigDecimal.ZERO);
            compensation = repository.insertTrade(ownerId, symbol, "SELL", original.quantity(),
                    original.price(), BigDecimal.ZERO, Instant.now(), "撤销买入 #" + original.id(),
                    original.id(), position.quantity(), next.quantity());
        } else {
            next = PortfolioCalculator.buy(current, original.quantity(), original.price(), BigDecimal.ZERO);
            compensation = repository.insertTrade(ownerId, symbol, "BUY", original.quantity(),
                    original.price(), BigDecimal.ZERO, Instant.now(), "撤销卖出 #" + original.id(),
                    original.id(), position.quantity(), next.quantity());
        }
        repository.upsertPosition(ownerId, symbol, next.quantity(), next.avgCost(), next.realizedPnl());
        return toTradeView(compensation, false);
    }

    @Transactional(readOnly = true)
    public List<InvestViews.TradeView> listTrades(String ownerId, String rawSymbol, int limit) {
        String symbol = rawSymbol == null || rawSymbol.isBlank() ? null : Symbols.normalize(rawSymbol);
        Set<UUID> reversed = repository.reversedTradeIds(ownerId);
        return repository.listTrades(ownerId, symbol, Math.min(Math.max(limit, 1), 500)).stream()
                .map(trade -> toTradeView(trade, reversed.contains(trade.id()))).toList();
    }

    @Transactional(readOnly = true)
    public InvestViews.PortfolioView portfolio(String ownerId) {
        List<InvestRecords.Position> positions = repository.listPositions(ownerId);
        Map<String, Quote> quotes = quotes(positions.stream().map(InvestRecords.Position::symbol).toList());
        BigDecimal totalMarket = BigDecimal.ZERO;
        BigDecimal totalCost = BigDecimal.ZERO;
        BigDecimal dayPnl = BigDecimal.ZERO;
        BigDecimal realized = BigDecimal.ZERO;
        List<InvestViews.HoldingView> holdings = new ArrayList<>();
        for (InvestRecords.Position position : positions) {
            Quote quote = quotes.get(position.symbol());
            BigDecimal price = quote != null && quote.price().signum() > 0
                    ? quote.price() : position.avgCost();
            BigDecimal marketValue = position.quantity().multiply(price);
            BigDecimal costValue = position.quantity().multiply(position.avgCost());
            BigDecimal pnl = marketValue.subtract(costValue);
            BigDecimal day = quote == null ? BigDecimal.ZERO
                    : quote.price().subtract(quote.prevClose()).multiply(position.quantity());
            totalMarket = totalMarket.add(marketValue);
            totalCost = totalCost.add(costValue);
            dayPnl = dayPnl.add(day);
            realized = realized.add(position.realizedPnl());
            holdings.add(new InvestViews.HoldingView(position.symbol(),
                    quote == null ? InstrumentCatalog.nameOf(position.symbol()) : quote.name(),
                    position.quantity(), position.avgCost(), price, marketValue, costValue, pnl,
                    PortfolioCalculator.pct(pnl, costValue), day, position.realizedPnl(),
                    BigDecimal.ZERO, quote == null ? "" : quote.source(),
                    quote != null && quote.stale()));
        }
        List<InvestViews.HoldingView> weighted = new ArrayList<>();
        for (InvestViews.HoldingView view : holdings) {
            BigDecimal weight = PortfolioCalculator.pct(view.marketValue(), totalMarket);
            weighted.add(new InvestViews.HoldingView(view.symbol(), view.name(), view.quantity(),
                    view.avgCost(), view.price(), view.marketValue(), view.costValue(), view.pnl(),
                    view.pnlPct(), view.dayPnl(), view.realizedPnl(), weight, view.source(), view.stale()));
        }
        BigDecimal totalPnl = totalMarket.subtract(totalCost);
        return new InvestViews.PortfolioView(totalMarket, totalCost, totalPnl,
                PortfolioCalculator.pct(totalPnl, totalCost), dayPnl, realized, weighted);
    }

    private InvestRecords.Position currentPosition(String ownerId, String symbol) {
        return repository.findPosition(ownerId, symbol)
                .orElse(new InvestRecords.Position(symbol, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, Instant.now()));
    }

    private Map<String, Quote> quotes(List<String> symbols) {
        Map<String, Quote> result = new LinkedHashMap<>();
        for (Quote quote : quoteCollector.quotes(symbols)) {
            result.put(quote.symbol(), quote);
        }
        return result;
    }

    private static String safeNote(String note) {
        if (note == null) {
            return "";
        }
        String value = note.trim();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }

    private static InvestViews.TradeView toTradeView(InvestRecords.Trade trade, boolean reversed) {
        return new InvestViews.TradeView(trade.id(), trade.symbol(), trade.side(), trade.quantity(),
                trade.price(), trade.fee(), trade.tradedAt(), trade.note(), trade.reversesTradeId(),
                trade.quantityBefore(), trade.quantityAfter(), trade.createdAt(), reversed);
    }
}
