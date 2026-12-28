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
        return fetchHistory(symbol, from, to, "qfq");
    }

    @Override
    public List<InvestRecords.DailyBar> historyDailyRaw(String symbol, LocalDate from, LocalDate to) {
        return fetchHistory(symbol, from, to, "");
    }

    /** 按结束日期向前翻页拉取（腾讯单次最多 800 根），用于回补 10 年日线。 */
    private List<InvestRecords.DailyBar> fetchHistory(String symbol, LocalDate from, LocalDate to, String adjust) {
        String normalized = Symbols.normalize(symbol);
        LocalDate today = LocalDate.now(ZONE);
        LocalDate start = from == null ? today.minusYears(10) : from;
        LocalDate cursor = to == null || to.isAfter(today) ? today : to;
        java.util.Map<LocalDate, InvestRecords.DailyBar> merged = new java.util.TreeMap<>();
        for (int loop = 0; loop < 15 && !cursor.isBefore(start); loop++) {
            try {
                String url = "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=" + normalized
                        + ",day," + start + "," + cursor + ",640," + adjust;
                byte[] bytes = getBytes(url, "https://gu.qq.com");
                JsonNode root = objectMapper.readTree(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
                JsonNode data = root.path("data").path(normalized);
                JsonNode rows = data.path(adjust.isEmpty() ? "day" : adjust + "day");
                if (!rows.isArray() || rows.isEmpty()) {
                    rows = data.path("day");
                }
                if (!rows.isArray() || rows.isEmpty()) {
                    break;
                }
                LocalDate earliest = null;
                for (JsonNode row : rows) {
                    if (!row.isArray() || row.size() < 6) {
                        continue;
                    }
                    LocalDate date;
                    try {
                        date = LocalDate.parse(row.get(0).asText());
                    } catch (Exception exception) {
                        continue;
                    }
                    if (date.isBefore(start) || date.isAfter(cursor)) {
                        continue;
                    }
                    if (earliest == null || date.isBefore(earliest)) {
                        earliest = date;
                    }
                    merged.computeIfAbsent(date, key -> new InvestRecords.DailyBar(normalized, date,
                            parseDecimal(row.get(1).asText()), parseDecimal(row.get(3).asText()),
                            parseDecimal(row.get(4).asText()), parseDecimal(row.get(2).asText()),
                            BigDecimal.ZERO, parseDecimal(row.get(5).asText()), BigDecimal.ZERO,
                            BigDecimal.ZERO, name()));
                }
                if (earliest == null || !earliest.isAfter(start)) {
                    break;
                }
                cursor = earliest.minusDays(1);
            } catch (Exception exception) {
                break;
            }
        }
        List<InvestRecords.DailyBar> result = new ArrayList<>();
        BigDecimal prevClose = BigDecimal.ZERO;
        for (InvestRecords.DailyBar bar : merged.values()) {
            BigDecimal prev = prevClose;
            if (prev.signum() <= 0) {
                prev = bar.open().signum() > 0 ? bar.open() : bar.close();
            }
            result.add(new InvestRecords.DailyBar(bar.symbol(), bar.tradeDate(), bar.open(), bar.high(),
                    bar.low(), bar.close(), prev, bar.volume(), bar.amount(),
                    changePct(bar.close(), prev), name()));
            prevClose = bar.close();
        }
        return result;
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
