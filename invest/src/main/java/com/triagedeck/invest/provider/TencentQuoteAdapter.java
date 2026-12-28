package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.domain.InvestRecords;

import org.springframework.stereotype.Component;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.Symbols;

@Component
public class TencentQuoteAdapter extends HttpQuoteSupport implements QuoteProvider {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter DTF_SLASH = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");
    private final ObjectMapper objectMapper;

    public TencentQuoteAdapter(ObjectMapper objectMapper, InvestProperties properties) {
        super(properties.getQuote().getRequestTimeout());
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return "tencent";
    }

    @Override
    public List<Instrument> search(String keyword) {
        return List.of();
    }

    @Override
    public List<Quote> batchQuotes(List<String> symbols) {
        if (symbols == null || symbols.isEmpty()) {
            return List.of();
        }
        try {
            String list = String.join(",", symbols.stream().map(Symbols::normalize).toList());
            byte[] bytes = getBytes("https://qt.gtimg.cn/q=" + list, "https://gu.qq.com");
            String body = decodeGbk(bytes);
            List<Quote> quotes = new ArrayList<>();
            for (String line : body.split(";")) {
                int eq = line.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String head = line.substring(0, eq).trim();
                String symbol = head.substring(head.lastIndexOf('_') + 1).trim();
                String payload = line.substring(eq + 1).trim();
                if (payload.startsWith("\"")) {
                    payload = payload.substring(1);
                }
                if (payload.endsWith("\"")) {
                    payload = payload.substring(0, payload.length() - 1);
                }
                String[] p = payload.split("~", -1);
                if (p.length < 35) {
                    continue;
                }
                String normalized = Symbols.normalize(symbol);
                boolean hk = normalized.startsWith("hk");
                BigDecimal price = parseDecimal(p[3]);
                BigDecimal prevClose = parseDecimal(p[4]);
                BigDecimal open = parseDecimal(p[5]);
                BigDecimal volume = parseDecimal(p[6]);
                if (!hk) {
                    volume = volume.multiply(BigDecimal.valueOf(100));
                }
                BigDecimal high = parseDecimal(p[33]);
                BigDecimal low = parseDecimal(p[34]);
                BigDecimal amount = p.length > 37 ? parseDecimal(p[37]) : BigDecimal.ZERO;
                if (!hk) {
                    amount = amount.multiply(BigDecimal.valueOf(10000));
                }
                BigDecimal change = price.subtract(prevClose);
                Instant quoteTime = parseTime(p[30]);
                quotes.add(new Quote(normalized, p[1], InstrumentCatalog.typeOf(symbol),
                        price, prevClose, open, high, low, change, changePct(price, prevClose),
                        volume, amount, quoteTime, name(), false));
            }
            return quotes;
        } catch (Exception exception) {
            return List.of();
        }
    }

    @Override
    public List<InvestRecords.DailyBar> historyDaily(String symbol, LocalDate from, LocalDate to) {
        String normalized = Symbols.normalize(symbol);
        List<InvestRecords.DailyBar> bars = new ArrayList<>();
        try {
            String url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=" + normalized
                    + ",day,,,800,qfq";
            byte[] bytes = getBytes(url, "https://gu.qq.com");
            JsonNode root = objectMapper.readTree(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            JsonNode rows = root.path("data").path(normalized).path("qfqday");
            if (!rows.isArray() || rows.isEmpty()) {
                rows = root.path("data").path(normalized).path("day");
            }
            if (!rows.isArray()) {
                return bars;
            }
            BigDecimal prevClose = BigDecimal.ZERO;
            for (JsonNode row : rows) {
                if (!row.isArray() || row.size() < 6) {
                    continue;
                }
                LocalDate date = LocalDate.parse(row.get(0).asText());
                if ((from != null && date.isBefore(from)) || (to != null && date.isAfter(to))) {
                    continue;
                }
                BigDecimal open = parseDecimal(row.get(1).asText());
                BigDecimal close = parseDecimal(row.get(2).asText());
                BigDecimal high = parseDecimal(row.get(3).asText());
                BigDecimal low = parseDecimal(row.get(4).asText());
                BigDecimal volume = parseDecimal(row.get(5).asText());
                if (prevClose.signum() <= 0) {
                    prevClose = open.signum() > 0 ? open : close;
                }
                bars.add(new InvestRecords.DailyBar(normalized, date, open, high, low, close,
                        prevClose, volume, BigDecimal.ZERO, changePct(close, prevClose), name()));
                prevClose = close;
            }
        } catch (Exception ignored) {
            return bars;
        }
        return bars;
    }

    private static Instant parseTime(String raw) {
        try {
            String value = raw.trim();
            return (value.contains("/")
                    ? LocalDateTime.parse(value, DTF_SLASH)
                    : LocalDateTime.parse(value, DTF)).atZone(ZONE).toInstant();
        } catch (Exception exception) {
            return Instant.now();
        }
    }
}
