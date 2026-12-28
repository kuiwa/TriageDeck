package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.Symbols;

@Component
public class EastmoneyQuoteAdapter extends HttpQuoteSupport implements QuoteProvider {

    private static final String QUOTE_URL =
            "https://push2.eastmoney.com/api/qt/ulist.np/get?fltt=2&fields=f12,f13,f14,f2,f3,f4,f5,f6,f15,f16,f17,f18,f124&secids=%s";
    private static final String SEARCH_URL =
            "https://searchapi.eastmoney.com/api/suggest/get?input=%s&type=14&token=D43BF722C8E33BDC906FB84D85E326E8&count=50";
    private static final String FUND_LIST_URL = "https://fund.eastmoney.com/js/fundcode_search.js";
    private static final String KLINE_URL =
            "https://push2his.eastmoney.com/api/qt/stock/kline/get?secid=%s&klt=%d&fqt=%d&beg=%s&end=%s&lmt=%d&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56,f57,f58";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter MINUTE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ObjectMapper objectMapper;
    private volatile List<Instrument> etfCatalog = List.of();
    private volatile long etfCatalogAt = 0L;

    public EastmoneyQuoteAdapter(ObjectMapper objectMapper, InvestProperties properties) {
        super(properties.getQuote().getRequestTimeout());
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "eastmoney";
    }

    @Override
    public List<Instrument> search(String keyword) {
        List<Instrument> result = new ArrayList<>(InstrumentCatalog.search(keyword));
        if (keyword == null || keyword.isBlank()) {
            return result;
        }
        String trimmed = keyword.trim();
        try {
            String json = getUtf8(java.net.URI.create(String.format(SEARCH_URL, encodeQuery(trimmed))));
            JsonNode root = objectMapper.readTree(json);
            JsonNode data = root.path("QuotationCodeTable").path("Data");
            if (data.isArray()) {
                for (JsonNode node : data) {
                    Instrument item = parseSearchItem(node);
                    if (item == null) {
                        continue;
                    }
                    if (result.stream().noneMatch(i -> i.symbol().equals(item.symbol()))) {
                        result.add(item);
                    }
                }
            }
        } catch (Exception ignored) {
            // 搜索失败时回退内置目录与直接代码
        }
        if (trimmed.toUpperCase().contains("ETF")) {
            String needle = trimmed.toUpperCase();
            for (Instrument item : etfCatalog()) {
                if ((item.name().toUpperCase().contains(needle) || item.symbol().contains(trimmed.toLowerCase()))
                        && result.stream().noneMatch(existing -> existing.symbol().equals(item.symbol()))) {
                    result.add(item);
                }
            }
        }
        if (trimmed.matches("(sh|sz|bj)?\\d{6}") || trimmed.matches("(hk)?\\d{5}") || trimmed.matches("\\d{1,4}")) {
            try {
                String symbol = Symbols.normalize(trimmed);
                if (result.stream().noneMatch(i -> i.symbol().equals(symbol))) {
                    result.add(0, new Instrument(symbol, InstrumentCatalog.nameOf(symbol),
                            InstrumentCatalog.typeOf(symbol), symbol.substring(0, 2).toUpperCase()));
                }
            } catch (IllegalArgumentException ignored) {
                // 非法代码忽略
            }
        }
        return result.size() > 50 ? result.subList(0, 50) : result;
    }

    /** 全量 A 股 ETF 目录（东方财富基金代码表），缓存 12 小时；用于输入“ETF/主题ETF”时补全 suggest 漏掉的 A 股 ETF。 */
    private List<Instrument> etfCatalog() {
        long now = System.currentTimeMillis();
        if (!etfCatalog.isEmpty() && now - etfCatalogAt < 12L * 3600 * 1000) {
            return etfCatalog;
        }
        try {
            byte[] raw = getBytes(FUND_LIST_URL, "https://fund.eastmoney.com/");
            String js = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
            int start = js.indexOf('[');
            int end = js.lastIndexOf(']');
            if (start < 0 || end <= start) {
                return etfCatalog;
            }
            JsonNode rows = objectMapper.readTree(js.substring(start, end + 1));
            List<Instrument> loaded = new ArrayList<>();
            if (rows.isArray()) {
                for (JsonNode row : rows) {
                    if (!row.isArray() || row.size() < 3) {
                        continue;
                    }
                    String code = row.get(0).asText("");
                    String name = row.get(2).asText("");
                    if (!code.matches("\\d{6}") || name.isBlank()) {
                        continue;
                    }
                    boolean exchangeTraded = code.startsWith("5") || code.startsWith("159");
                    if (!exchangeTraded || !name.toUpperCase().contains("ETF") || name.contains("联接")) {
                        continue;
                    }
                    String exchange = code.startsWith("5") ? "sh" : "sz";
                    loaded.add(new Instrument(exchange + code, name, "STOCK", exchange.toUpperCase()));
                }
            }
            if (!loaded.isEmpty()) {
                etfCatalog = List.copyOf(loaded);
                etfCatalogAt = now;
            }
        } catch (Exception ignored) {
            // 目录拉取失败不影响 suggest 搜索
        }
        return etfCatalog;
    }

    /** 解析东方财富 suggest 条目：仅保留 A 股、指数与 ETF（含所有场内基金），剔除新三板等非目标品种。 */
    Instrument parseSearchItem(JsonNode node) {
        String code = node.path("Code").asText("");
        String quoteId = node.path("QuoteID").asText("");
        String name = node.path("Name").asText("");
        String securityType = node.path("SecurityTypeName").asText("");
        String classify = node.path("Classify").asText("");
        if (!quoteId.contains(".") || !(code.matches("\\d{6}") || code.matches("\\d{5}"))) {
            return null;
        }
        String market = quoteId.substring(0, quoteId.indexOf('.'));
        boolean hk = "116".equals(market) || "128".equals(market) || "HK".equalsIgnoreCase(classify);
        if (hk && code.matches("\\d{5}")) {
            if (isWarrant(name)) {
                return null;
            }
            return new Instrument("hk" + code, name.isEmpty() ? "hk" + code : name, "STOCK", "HK");
        }
        if (code.matches("\\d{6}") == false) {
            return null;
        }
        String exchange = "1".equals(market) ? "sh"
                : (code.startsWith("4") || code.startsWith("8") ? "bj" : "sz");
        boolean index = "Index".equalsIgnoreCase(classify) || securityType.contains("指数");
        boolean stock = "AStock".equalsIgnoreCase(classify) || securityType.endsWith("A");
        boolean exchangeFund = code.startsWith("5") || code.startsWith("15")
                || code.startsWith("16") || code.startsWith("18");
        boolean etf = "Fund".equalsIgnoreCase(classify) && exchangeFund;
        if (!index && !stock && !etf) {
            return null;
        }
        String symbol = exchange + code;
        String type = index ? "INDEX" : "STOCK";
        return new Instrument(symbol, name.isEmpty() ? symbol : name, type, exchange.toUpperCase());
    }

    private static boolean isWarrant(String name) {
        if (name == null) {
            return false;
        }
        return name.contains("购") || name.contains("沽") || name.contains("牛") || name.contains("熊")
                || name.contains("证") || name.contains("轮") || name.contains("界内");
    }

    @Override
    public List<Quote> batchQuotes(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        List<String> normalized = symbols.stream().map(Symbols::normalize).distinct().toList();
        String secids = String.join(",", normalized.stream().map(Symbols::secid).toList());
        try {
            String json = getUtf8(java.net.URI.create(String.format(QUOTE_URL, secids)));
            JsonNode root = objectMapper.readTree(json);
            JsonNode diff = root.path("data").path("diff");
            List<Quote> quotes = new ArrayList<>();
            if (diff.isArray()) {
                for (JsonNode node : diff) {
                    Quote quote = parseQuote(node, normalized);
                    if (quote != null) {
                        quotes.add(quote);
                    }
                }
            } else if (diff.isObject()) {
                diff.fields().forEachRemaining(entry -> {
                    Quote quote = parseQuote(entry.getValue(), normalized);
                    if (quote != null) {
                        quotes.add(quote);
                    }
                });
            }
            return quotes;
        } catch (Exception exception) {
            return List.of();
        }
    }

    private Quote parseQuote(JsonNode node, List<String> requested) {
        String code = node.path("f12").asText("");
        String market = node.path("f13").asText("");
        boolean hk = "116".equals(market) || "128".equals(market);
        if (!code.matches("\\d{6}") && !(hk && code.matches("\\d{5}"))) {
            return null;
        }
        String exchange = hk ? "hk"
                : ("1".equals(market) ? "sh" : (code.startsWith("4") || code.startsWith("8") ? "bj" : "sz"));
        String symbol = exchange + code;
        if (!requested.contains(symbol)) {
            return null;
        }
        BigDecimal price = decimal(node, "f2");
        if (hk && price.signum() <= 0) {
            return null;
        }
        BigDecimal prevClose = decimal(node, "f18");
        BigDecimal change = decimal(node, "f4");
        BigDecimal changePct = decimal(node, "f3");
        if (changePct.signum() == 0 && price.signum() > 0 && prevClose.signum() > 0) {
            changePct = changePct(price, prevClose);
        }
        long epoch = node.path("f124").asLong(0);
        Instant quoteTime = epoch > 0 ? Instant.ofEpochSecond(epoch) : Instant.now();
        String name = node.path("f14").asText("");
        String type = InstrumentCatalog.typeOf(symbol);
        return new Quote(symbol, name.isEmpty() ? InstrumentCatalog.nameOf(symbol) : name, type,
                price, prevClose, decimal(node, "f17"), decimal(node, "f15"), decimal(node, "f16"),
                change, changePct, decimal(node, "f5"), decimal(node, "f6"),
                quoteTime, name(), false);
    }

    @Override
    public List<InvestRecords.DailyBar> historyDaily(String symbol, LocalDate from, LocalDate to) {
        String normalized = Symbols.normalize(symbol);
        String url = String.format(KLINE_URL, Symbols.secid(normalized), 101, 1,
                from.format(DateTimeFormatter.BASIC_ISO_DATE),
                to.format(DateTimeFormatter.BASIC_ISO_DATE), 1000000);
        return parseKlines(normalized, url, false, from, to);
    }

    @Override
    public List<InvestRecords.MinuteBar> historyMinute(String symbol, String period) {
        String normalized = Symbols.normalize(symbol);
        int klt = "5".equals(period) ? 5 : 1;
        String url = String.format(KLINE_URL, Symbols.secid(normalized), klt, 1,
                "0", "20500101", 320);
        List<InvestRecords.MinuteBar> bars = new ArrayList<>();
        try {
            String json = getUtf8(java.net.URI.create(url));
            JsonNode root = objectMapper.readTree(json);
            JsonNode klines = root.path("data").path("klines");
            if (!klines.isArray()) {
                return bars;
            }
            for (JsonNode node : klines) {
                String[] parts = node.asText("").split(",");
                if (parts.length < 7) {
                    continue;
                }
                LocalDateTime dt;
                try {
                    dt = LocalDateTime.parse(parts[0], MINUTE_FMT);
                } catch (DateTimeParseException exception) {
                    continue;
                }
                bars.add(new InvestRecords.MinuteBar(normalized, period, dt.atZone(ZONE).toInstant(),
                        parseDecimal(parts[1]), parseDecimal(parts[3]), parseDecimal(parts[4]),
                        parseDecimal(parts[2]), parseDecimal(parts[5]), parseDecimal(parts[6])));
            }
        } catch (Exception ignored) {
            return bars;
        }
        return bars;
    }

    private List<InvestRecords.DailyBar> parseKlines(String symbol, String url, boolean minute,
                                                     LocalDate from, LocalDate to) {
        List<InvestRecords.DailyBar> bars = new ArrayList<>();
        try {
            String json = getUtf8(url);
            JsonNode root = objectMapper.readTree(json);
            JsonNode klines = root.path("data").path("klines");
            if (!klines.isArray()) {
                return bars;
            }
            BigDecimal prevClose = BigDecimal.ZERO;
            for (JsonNode node : klines) {
                String[] parts = node.asText("").split(",");
                if (parts.length < 7) {
                    continue;
                }
                LocalDate tradeDate = LocalDate.parse(parts[0]);
                if ((from != null && tradeDate.isBefore(from)) || (to != null && tradeDate.isAfter(to))) {
                    continue;
                }
                BigDecimal open = parseDecimal(parts[1]);
                BigDecimal close = parseDecimal(parts[2]);
                BigDecimal high = parseDecimal(parts[3]);
                BigDecimal low = parseDecimal(parts[4]);
                BigDecimal volume = parseDecimal(parts[5]);
                BigDecimal amount = parseDecimal(parts[6]);
                if (prevClose.signum() <= 0) {
                    prevClose = open.signum() > 0 ? open : close;
                }
                bars.add(new InvestRecords.DailyBar(symbol, tradeDate, open, high, low, close,
                        prevClose, volume, amount, changePct(close, prevClose), name()));
                prevClose = close;
            }
        } catch (Exception ignored) {
            return bars;
        }
        return bars;
    }
}
