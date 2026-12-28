package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.InstrumentCatalog;
import com.triagedeck.invest.repo.MarketRepository;

/** 计算并落库长/中/短期指标快照（基于前复权日线），供建议上下文与前端展示直接读取。 */
@Service
public class IndicatorService {

    private static final Logger log = LoggerFactory.getLogger(IndicatorService.class);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final MarketRepository marketRepository;
    private final ObjectMapper objectMapper;

    public IndicatorService(MarketRepository marketRepository, ObjectMapper objectMapper) {
        this.marketRepository = marketRepository;
        this.objectMapper = objectMapper;
    }

    public void computeAndStore(String symbol) {
        LocalDate today = LocalDate.now();
        List<InvestRecords.DailyBar> bars = marketRepository.findDaily(symbol, today.minusYears(11), today);
        if (bars.size() < 20) {
            return;
        }
        Map<String, Object> metrics = compute(symbol, bars);
        String benchmark = String.valueOf(metrics.getOrDefault("benchmarkSymbol", ""));
        try {
            marketRepository.upsertIndicator(symbol, bars.get(bars.size() - 1).tradeDate(), benchmark,
                    objectMapper.writeValueAsString(metrics));
        } catch (Exception exception) {
            log.warn("action=invest_indicator_store_failed symbol={} error={}",
                    symbol, exception.getClass().getSimpleName());
        }
    }

    public Map<String, Object> compute(String symbol, List<InvestRecords.DailyBar> bars) {
        List<BigDecimal> closes = bars.stream().map(InvestRecords.DailyBar::close).toList();
        BigDecimal last = closes.get(closes.size() - 1);
        LocalDate lastDate = bars.get(bars.size() - 1).tradeDate();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("asOf", lastDate.toString());
        m.put("close", num(last));
        m.put("bars", bars.size());

        // 长期位置
        m.put("pctRank3y", percentile(bars, last, lastDate.minusYears(3)));
        m.put("pctRank5y", percentile(bars, last, lastDate.minusYears(5)));
        m.put("pctRank10y", percentile(bars, last, lastDate.minusYears(10)));
        m.put("drawdownFromHigh3y", drawdownFromHigh(bars, last, lastDate.minusYears(3)));
        m.put("drawdownFromHigh5y", drawdownFromHigh(bars, last, lastDate.minusYears(5)));
        m.put("drawdownFromHigh10y", drawdownFromHigh(bars, last, lastDate.minusYears(10)));
        m.put("high52w", highLow(bars, lastDate.minusYears(1), true));
        m.put("low52w", highLow(bars, lastDate.minusYears(1), false));
        m.put("volatility60d", volatility(closes, 60));
        m.put("volatility250d", volatility(closes, 250));
        m.put("maxDrawdown3y", maxDrawdown(bars, lastDate.minusYears(3)));
        m.put("maxDrawdown5y", maxDrawdown(bars, lastDate.minusYears(5)));
        m.put("return1y", periodReturn(bars, lastDate.minusYears(1), last));
        m.put("return3y", periodReturn(bars, lastDate.minusYears(3), last));
        m.put("return5y", periodReturn(bars, lastDate.minusYears(5), last));
        m.put("quarterlyReturns", quarterlyReturns(bars, 8));
        m.put("yearlyReturns", yearlyReturns(bars, 5));

        // 中期趋势
        for (int window : new int[]{5, 10, 20, 60, 120, 250}) {
            m.put("ma" + window, ma(closes, window));
        }
        m.put("priceVsMa20Pct", vs(last, ma(closes, 20)));
        m.put("priceVsMa60Pct", vs(last, ma(closes, 60)));
        m.put("priceVsMa250Pct", vs(last, ma(closes, 250)));
        m.put("ma20Slope5d", slope(closes, 20, 5));
        m.put("ma60Slope20d", slope(closes, 60, 20));
        for (int days : new int[]{5, 10, 20, 60, 120, 250}) {
            m.put("return" + days + "d", periodReturnByBars(closes, days));
        }
        m.put("high20d", rangeHigh(bars, 20));
        m.put("low20d", rangeLow(bars, 20));

        // 短期波段
        m.put("rsi14", rsi(closes, 14));
        double[] macd = macd(closes);
        m.put("macdDif", round(macd[0]));
        m.put("macdDea", round(macd[1]));
        m.put("macdHist", round(macd[2]));
        m.put("atr14Pct", atrPct(bars, 14));
        m.put("volRatio20d", volRatio(bars, 20));
        m.put("volRatio60d", volRatio(bars, 60));
        m.put("positionIn20dRangePct", positionInRange(bars, last, 20));
        m.put("amplitude20dAvgPct", amplitudeAvg(bars, 20));

        // 基准相对强弱
        String benchmark = "sh000300";
        if (symbol.startsWith("sz399") || symbol.startsWith("sh000688")) {
            benchmark = "sz399001";
        } else if (symbol.equals("sh000300")) {
            benchmark = "sh000001";
        }
        m.put("benchmarkSymbol", benchmark);
        List<InvestRecords.DailyBar> bmBars = marketRepository.findDaily(benchmark,
                lastDate.minusDays(400), lastDate);
        if (bmBars.size() > 20) {
            BigDecimal bmLast = bmBars.get(bmBars.size() - 1).close();
            for (int days : new int[]{20, 60, 250}) {
                BigDecimal bmRet = periodReturnByBars(bmBars.stream().map(InvestRecords.DailyBar::close).toList(), days);
                BigDecimal own = (BigDecimal) m.get("return" + days + "d");
                m.put("benchmarkReturn" + days + "d", num(bmRet));
                if (own != null && bmRet != null) {
                    m.put("relativeStrength" + days + "d", round(own.doubleValue() - bmRet.doubleValue()));
                }
            }
            m.put("benchmarkClose", num(bmLast));
        }
        return m;
    }

    private static BigDecimal ma(List<BigDecimal> closes, int window) {
        if (closes.size() < window) {
            return null;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = closes.size() - window; i < closes.size(); i++) {
            sum = sum.add(closes.get(i));
        }
        return num(sum.divide(BigDecimal.valueOf(window), MathContext.DECIMAL64));
    }

    private static BigDecimal percentile(List<InvestRecords.DailyBar> bars, BigDecimal last, LocalDate from) {
        List<BigDecimal> inRange = bars.stream().filter(b -> !b.tradeDate().isBefore(from))
                .map(InvestRecords.DailyBar::close).toList();
        if (inRange.size() < 20) {
            return null;
        }
        long lower = inRange.stream().filter(c -> c.compareTo(last) <= 0).count();
        return num(BigDecimal.valueOf(lower).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(inRange.size()), 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal drawdownFromHigh(List<InvestRecords.DailyBar> bars, BigDecimal last, LocalDate from) {
        BigDecimal high = highLow(bars, from, true);
        if (high == null || high.signum() <= 0) {
            return null;
        }
        return num(last.subtract(high).multiply(HUNDRED).divide(high, 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal highLow(List<InvestRecords.DailyBar> bars, LocalDate from, boolean high) {
        List<InvestRecords.DailyBar> range = bars.stream().filter(b -> !b.tradeDate().isBefore(from)).toList();
        if (range.isEmpty()) {
            return null;
        }
        BigDecimal best = null;
        for (InvestRecords.DailyBar bar : range) {
            BigDecimal value = high ? bar.high() : bar.low();
            if (value == null || value.signum() <= 0) {
                continue;
            }
            if (best == null || (high ? value.compareTo(best) > 0 : value.compareTo(best) < 0)) {
                best = value;
            }
        }
        return best;
    }

    private static BigDecimal maxDrawdown(List<InvestRecords.DailyBar> bars, LocalDate from) {
        List<InvestRecords.DailyBar> range = bars.stream().filter(b -> !b.tradeDate().isBefore(from)).toList();
        if (range.size() < 2) {
            return null;
        }
        BigDecimal peak = range.get(0).close();
        BigDecimal worst = BigDecimal.ZERO;
        for (InvestRecords.DailyBar bar : range) {
            if (bar.close().compareTo(peak) > 0) {
                peak = bar.close();
            }
            if (peak.signum() > 0) {
                BigDecimal dd = bar.close().subtract(peak).multiply(HUNDRED)
                        .divide(peak, 2, RoundingMode.HALF_UP);
                if (dd.compareTo(worst) < 0) {
                    worst = dd;
                }
            }
        }
        return num(worst);
    }

    private static BigDecimal volatility(List<BigDecimal> closes, int window) {
        if (closes.size() < window + 1) {
            window = closes.size() - 1;
        }
        if (window < 2) {
            return null;
        }
        int start = closes.size() - window - 1;
        List<Double> returns = new ArrayList<>();
        for (int i = start + 1; i < closes.size(); i++) {
            double prev = closes.get(i - 1).doubleValue();
            if (prev > 0) {
                returns.add(closes.get(i).doubleValue() / prev - 1);
            }
        }
        if (returns.size() < 2) {
            return null;
        }
        double mean = returns.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double variance = returns.stream().mapToDouble(r -> (r - mean) * (r - mean)).sum()
                / (returns.size() - 1);
        return round(Math.sqrt(variance) * Math.sqrt(250) * 100);
    }

    private static BigDecimal periodReturn(List<InvestRecords.DailyBar> bars, LocalDate from, BigDecimal last) {
        List<InvestRecords.DailyBar> range = bars.stream().filter(b -> !b.tradeDate().isBefore(from)).toList();
        if (range.isEmpty()) {
            return null;
        }
        BigDecimal base = range.get(0).close();
        if (base.signum() <= 0) {
            return null;
        }
        return num(last.subtract(base).multiply(HUNDRED).divide(base, 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal periodReturnByBars(List<BigDecimal> closes, int days) {
        if (closes.size() <= days) {
            return null;
        }
        BigDecimal base = closes.get(closes.size() - days - 1);
        BigDecimal last = closes.get(closes.size() - 1);
        if (base.signum() <= 0) {
            return null;
        }
        return num(last.subtract(base).multiply(HUNDRED).divide(base, 2, RoundingMode.HALF_UP));
    }

    private static List<Map<String, Object>> quarterlyReturns(List<InvestRecords.DailyBar> bars, int count) {
        Map<String, BigDecimal> lastByQuarter = new java.util.TreeMap<>();
        for (InvestRecords.DailyBar bar : bars) {
            int q = (bar.tradeDate().getMonthValue() - 1) / 3 + 1;
            lastByQuarter.put(bar.tradeDate().getYear() + "-Q" + q, bar.close());
        }
        List<Map.Entry<String, BigDecimal>> entries = new ArrayList<>(lastByQuarter.entrySet());
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = Math.max(1, entries.size() - count); i < entries.size(); i++) {
            BigDecimal prev = entries.get(i - 1).getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("quarter", entries.get(i).getKey());
            item.put("returnPct", prev.signum() > 0 ? num(entries.get(i).getValue().subtract(prev)
                    .multiply(HUNDRED).divide(prev, 2, RoundingMode.HALF_UP)) : null);
            result.add(item);
        }
        return result;
    }

    private static List<Map<String, Object>> yearlyReturns(List<InvestRecords.DailyBar> bars, int count) {
        Map<Integer, BigDecimal> lastByYear = new java.util.TreeMap<>();
        for (InvestRecords.DailyBar bar : bars) {
            lastByYear.put(bar.tradeDate().getYear(), bar.close());
        }
        List<Map.Entry<Integer, BigDecimal>> entries = new ArrayList<>(lastByYear.entrySet());
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = Math.max(1, entries.size() - count); i < entries.size(); i++) {
            BigDecimal prev = entries.get(i - 1).getValue();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("year", entries.get(i).getKey());
            item.put("returnPct", prev.signum() > 0 ? num(entries.get(i).getValue().subtract(prev)
                    .multiply(HUNDRED).divide(prev, 2, RoundingMode.HALF_UP)) : null);
            result.add(item);
        }
        return result;
    }

    private static BigDecimal slope(List<BigDecimal> closes, int window, int days) {
        BigDecimal current = ma(closes, window);
        if (current == null || closes.size() < window + days) {
            return null;
        }
        List<BigDecimal> past = closes.subList(0, closes.size() - days);
        BigDecimal previous = ma(past, window);
        if (previous == null || previous.signum() <= 0) {
            return null;
        }
        return num(current.subtract(previous).multiply(HUNDRED).divide(previous, 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal vs(BigDecimal price, BigDecimal base) {
        if (price == null || base == null || base.signum() <= 0) {
            return null;
        }
        return num(price.subtract(base).multiply(HUNDRED).divide(base, 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal rsi(List<BigDecimal> closes, int period) {
        if (closes.size() < period + 2) {
            return null;
        }
        double gain = 0;
        double loss = 0;
        for (int i = closes.size() - period; i < closes.size(); i++) {
            double diff = closes.get(i).doubleValue() - closes.get(i - 1).doubleValue();
            if (diff >= 0) {
                gain += diff;
            } else {
                loss -= diff;
            }
        }
        if (loss == 0) {
            return round(100);
        }
        double rs = gain / loss;
        return round(100 - 100 / (1 + rs));
    }

    private static double[] macd(List<BigDecimal> closes) {
        double[] ema12 = ema(closes, 12);
        double[] ema26 = ema(closes, 26);
        int n = closes.size();
        double[] dif = new double[n];
        for (int i = 0; i < n; i++) {
            dif[i] = ema12[i] - ema26[i];
        }
        double dea = dif[0];
        for (int i = 1; i < n; i++) {
            dea = dea + (dif[i] - dea) * 2.0 / 10.0;
        }
        double lastDif = dif[n - 1];
        return new double[]{lastDif, dea, (lastDif - dea) * 2};
    }

    private static double[] ema(List<BigDecimal> closes, int period) {
        int n = closes.size();
        double[] out = new double[n];
        double k = 2.0 / (period + 1);
        out[0] = closes.get(0).doubleValue();
        for (int i = 1; i < n; i++) {
            out[i] = closes.get(i).doubleValue() * k + out[i - 1] * (1 - k);
        }
        return out;
    }

    private static BigDecimal atrPct(List<InvestRecords.DailyBar> bars, int period) {
        if (bars.size() < period + 1) {
            return null;
        }
        double tr = 0;
        int start = bars.size() - period;
        for (int i = start; i < bars.size(); i++) {
            InvestRecords.DailyBar bar = bars.get(i);
            double prev = bars.get(i - 1).close().doubleValue();
            double high = bar.high().doubleValue();
            double low = bar.low().doubleValue();
            tr += Math.max(high - low, Math.max(Math.abs(high - prev), Math.abs(low - prev)));
        }
        double atr = tr / period;
        double close = bars.get(bars.size() - 1).close().doubleValue();
        return close > 0 ? round(atr / close * 100) : null;
    }

    private static BigDecimal volRatio(List<InvestRecords.DailyBar> bars, int window) {
        if (bars.size() < window + 1) {
            return null;
        }
        double sum = 0;
        for (int i = bars.size() - window - 1; i < bars.size() - 1; i++) {
            sum += bars.get(i).volume().doubleValue();
        }
        double avg = sum / window;
        if (avg <= 0) {
            return null;
        }
        return round(bars.get(bars.size() - 1).volume().doubleValue() / avg);
    }

    private static BigDecimal rangeHigh(List<InvestRecords.DailyBar> bars, int window) {
        int start = Math.max(0, bars.size() - window);
        BigDecimal high = null;
        for (int i = start; i < bars.size(); i++) {
            if (high == null || bars.get(i).high().compareTo(high) > 0) {
                high = bars.get(i).high();
            }
        }
        return high == null ? null : num(high);
    }

    private static BigDecimal rangeLow(List<InvestRecords.DailyBar> bars, int window) {
        int start = Math.max(0, bars.size() - window);
        BigDecimal low = null;
        for (int i = start; i < bars.size(); i++) {
            if (low == null || bars.get(i).low().compareTo(low) < 0) {
                low = bars.get(i).low();
            }
        }
        return low == null ? null : num(low);
    }

    private static BigDecimal positionInRange(List<InvestRecords.DailyBar> bars, BigDecimal last, int window) {
        BigDecimal high = rangeHigh(bars, window);
        BigDecimal low = rangeLow(bars, window);
        if (high == null || low == null || high.compareTo(low) <= 0) {
            return null;
        }
        return num(last.subtract(low).multiply(HUNDRED).divide(high.subtract(low), 2, RoundingMode.HALF_UP));
    }

    private static BigDecimal amplitudeAvg(List<InvestRecords.DailyBar> bars, int window) {
        int start = Math.max(0, bars.size() - window);
        double sum = 0;
        int count = 0;
        for (int i = start; i < bars.size(); i++) {
            InvestRecords.DailyBar bar = bars.get(i);
            double prev = bar.prevClose().doubleValue();
            if (prev > 0) {
                sum += (bar.high().doubleValue() - bar.low().doubleValue()) / prev * 100;
                count++;
            }
        }
        return count > 0 ? round(sum / count) : null;
    }

    private static BigDecimal num(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal round(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return null;
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
