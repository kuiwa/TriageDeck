package com.triagedeck.invest.market;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.triagedeck.invest.provider.Instrument;

/** 内置常见宽基指数与常用别名，保证离线时也能搜索并展示。 */
public final class InstrumentCatalog {

    private static final Map<String, Instrument> BUILTIN = new LinkedHashMap<>();

    static {
        add("sh000001", "上证指数", "INDEX");
        add("sz399001", "深证成指", "INDEX");
        add("sz399006", "创业板指", "INDEX");
        add("sh000300", "沪深300", "INDEX");
        add("sh000905", "中证500", "INDEX");
        add("sh000852", "中证1000", "INDEX");
        add("sh000016", "上证50", "INDEX");
        add("sh000688", "科创50", "INDEX");
        add("sz399005", "中小100", "INDEX");
        add("sh600519", "贵州茅台", "STOCK");
        add("sh601318", "中国平安", "STOCK");
        add("sh600036", "招商银行", "STOCK");
        add("sz000001", "平安银行", "STOCK");
        add("sz000858", "五粮液", "STOCK");
        add("sz300750", "宁德时代", "STOCK");
        add("sh510300", "沪深300ETF", "STOCK");
    }

    private InstrumentCatalog() {
    }

    private static void add(String symbol, String name, String type) {
        BUILTIN.put(symbol, new Instrument(symbol, name, type, symbol.substring(0, 2).toUpperCase()));
    }

    public static List<Instrument> search(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return List.copyOf(BUILTIN.values());
        }
        String key = keyword.trim().toLowerCase();
        return BUILTIN.values().stream()
                .filter(item -> item.symbol().contains(key) || item.name().toLowerCase().contains(key))
                .toList();
    }

    public static String nameOf(String symbol) {
        Instrument item = BUILTIN.get(symbol);
        return item == null ? symbol.toUpperCase() : item.name();
    }

    public static String typeOf(String symbol) {
        Instrument item = BUILTIN.get(symbol);
        return item == null ? Symbols.inferType(symbol) : item.type();
    }
}
