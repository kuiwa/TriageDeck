package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.Symbols;

@Component
public class TencentQuoteAdapter extends HttpQuoteSupport implements QuoteProvider {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    public TencentQuoteAdapter(InvestProperties properties) {
        super(properties.getQuote().getRequestTimeout());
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
                BigDecimal price = parseDecimal(p[3]);
                BigDecimal prevClose = parseDecimal(p[4]);
                BigDecimal open = parseDecimal(p[5]);
                BigDecimal volume = parseDecimal(p[6]).multiply(BigDecimal.valueOf(100));
                BigDecimal high = parseDecimal(p[33]);
                BigDecimal low = parseDecimal(p[34]);
                BigDecimal amount = p.length > 37 ? parseDecimal(p[37]).multiply(BigDecimal.valueOf(10000)) : BigDecimal.ZERO;
                BigDecimal change = price.subtract(prevClose);
                Instant quoteTime = parseTime(p[30]);
                quotes.add(new Quote(Symbols.normalize(symbol), p[1], InstrumentCatalog.typeOf(symbol),
                        price, prevClose, open, high, low, change, changePct(price, prevClose),
                        volume, amount, quoteTime, name(), false));
            }
            return quotes;
        } catch (Exception exception) {
            return List.of();
        }
    }

    private static Instant parseTime(String raw) {
        try {
            return LocalDateTime.parse(raw.trim(), DTF).atZone(ZONE).toInstant();
        } catch (Exception exception) {
            return Instant.now();
        }
    }
}
