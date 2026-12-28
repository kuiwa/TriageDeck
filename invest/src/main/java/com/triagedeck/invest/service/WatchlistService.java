package com.triagedeck.invest.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import com.triagedeck.invest.repo.WatchlistRepository;

@Service
public class WatchlistService {

    private final WatchlistRepository repository;
    private final QuoteCollector quoteCollector;
    private final TaskRunner taskRunner;

    public WatchlistService(WatchlistRepository repository, QuoteCollector quoteCollector,
                            TaskRunner taskRunner) {
        this.repository = repository;
        this.quoteCollector = quoteCollector;
        this.taskRunner = taskRunner;
    }

    @Transactional(readOnly = true)
    public List<InvestViews.WatchItemView> list(String ownerId) {
        List<InvestRecords.WatchItem> items = repository.list(ownerId);
        Map<String, Quote> quotes = new LinkedHashMap<>();
        for (Quote quote : quoteCollector.quotes(items.stream().map(InvestRecords.WatchItem::symbol).toList())) {
            quotes.put(quote.symbol(), quote);
        }
        return items.stream().map(item -> new InvestViews.WatchItemView(item.id(), item.symbol(),
                item.name(), item.type(), item.sortOrder(), QuoteViews.of(quotes.get(item.symbol())))).toList();
    }

    @Transactional
    public InvestViews.WatchItemView add(String ownerId, InvestRequests.WatchlistAdd request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        String symbol = Symbols.normalize(request.symbol());
        String name = request.name() == null || request.name().isBlank()
                ? InstrumentCatalog.nameOf(symbol) : request.name().trim();
        String type = request.type() == null || request.type().isBlank()
                ? InstrumentCatalog.typeOf(symbol) : request.type().trim().toUpperCase();
        if (!"STOCK".equals(type) && !"INDEX".equals(type)) {
            throw InvestException.validation("标的类型只能是 STOCK 或 INDEX");
        }
        InvestRecords.WatchItem item = repository.add(ownerId, symbol, name, type);
        String toBackfill = symbol;
        taskRunner.run("invest_history_backfill", () -> quoteCollector.backfillDaily(toBackfill));
        return new InvestViews.WatchItemView(item.id(), item.symbol(), item.name(), item.type(),
                item.sortOrder(), null);
    }

    @Transactional
    public void reorder(String ownerId, UUID id, Integer sortOrder) {
        if (sortOrder == null) {
            throw InvestException.validation("排序值不能为空");
        }
        if (repository.reorder(ownerId, id, sortOrder) == 0) {
            throw InvestException.notFound("自选不存在");
        }
    }

    @Transactional
    public void delete(String ownerId, UUID id) {
        if (repository.delete(ownerId, id) == 0) {
            throw InvestException.notFound("自选不存在");
        }
    }
}
