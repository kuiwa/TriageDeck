package com.triagedeck.invest.provider;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.triagedeck.invest.config.InvestProperties;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.market.Symbols;

@Component
public class SinaQuoteAdapter extends HttpQuoteSupport implements QuoteProvider {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public SinaQuoteAdapter(InvestProperties properties) {
        super(properties.getQuote().getRequestTimeout());
    }

    @Override
    public String name() {
        return "sina";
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
            byte[] bytes = getBytes("https://hq.sinajs.cn/list=" + list, "https://finance.sina.com.cn");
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
                String[] parts = payload.split(",", -1);
                if (parts.length < 32) {
                    continue;
                }
                String name = parts[0];
                BigDecimal open = parseDecimal(parts[1]);
                BigDecimal prevClose = parseDecimal(parts[2]);
                BigDecimal price = parseDecimal(parts[3]);
                BigDecimal high = parseDecimal(parts[4]);
                BigDecimal low = parseDecimal(parts[5]);
                BigDecimal volume = parseDecimal(parts[8]);
                BigDecimal amount = parseDecimal(parts[9]);
                Instant quoteTime = parseDateTime(parts[30], parts[31]);
                BigDecimal change = price.subtract(prevClose);
                quotes.add(new Quote(Symbols.normalize(symbol), name, InstrumentCatalog.typeOf(symbol),
                        price, prevClose, open, high, low, change, changePct(price, prevClose),
                        volume, amount, quoteTime, name(), false));
            }
            return quotes;
        } catch (Exception exception) {
            return List.of();
        }
    }

    private static Instant parseDateTime(String date, String time) {
        try {
            return LocalDateTime.of(LocalDate.parse(date, DATE_FMT), LocalTime.parse(time, TIME_FMT))
                    .atZone(ZONE).toInstant();
        } catch (Exception exception) {
            return Instant.now();
        }
    }
}
