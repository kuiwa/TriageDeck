package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.QuoteCollector;
import com.triagedeck.invest.repo.AdviceRepository;

/** 决策结果自动评估：T+1 / T+3 / T+5 / T+20 交易日收益、区间最大涨跌与方向正确性。 */
@Service
public class EvaluationService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);
    private static final List<Integer> HORIZONS = List.of(1, 3, 5, 20);
    private static final BigDecimal SIDEWAYS_BAND = BigDecimal.valueOf(5);

    private final AdviceRepository adviceRepository;
    private final QuoteCollector quoteCollector;

    public EvaluationService(AdviceRepository adviceRepository, QuoteCollector quoteCollector) {
        this.adviceRepository = adviceRepository;
        this.quoteCollector = quoteCollector;
    }

    @Scheduled(cron = "0 0 16 * * MON-FRI", zone = "Asia/Shanghai")
    public void scheduledEvaluate() {
        evaluatePending();
    }

    public int evaluatePending() {
        List<InvestRecords.Advice> pending = adviceRepository.listPendingForEval(200);
        int evaluated = 0;
        for (InvestRecords.Advice advice : pending) {
            try {
                if (evaluateOne(advice)) {
                    evaluated++;
                }
            } catch (Exception exception) {
                log.warn("action=invest_eval_failed adviceId={} error={}",
                        advice.id(), exception.getClass().getSimpleName());
            }
        }
        if (evaluated > 0) {
            log.info("action=invest_eval_batch evaluated={}", evaluated);
        }
        return evaluated;
    }

    /** 评估单条建议；所有可达窗口写完后标记 EVALUATED。 */
    public boolean evaluateOne(InvestRecords.Advice advice) {
        if (advice.triggerPrice() == null || advice.triggerPrice().signum() <= 0) {
            adviceRepository.markEvaluated(advice.id());
            return true;
        }
        LocalDate triggerDate = advice.createdAt().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
        List<InvestRecords.DailyBar> bars = new ArrayList<>(quoteCollector.dailyHistory(advice.symbol(),
                triggerDate.minusDays(7), triggerDate.plusDays(60)));
        bars.removeIf(bar -> !bar.tradeDate().isAfter(triggerDate));
        int createdHorizons = 0;
        for (int horizon : HORIZONS) {
            if (bars.size() < horizon) {
                continue;
            }
            List<InvestRecords.DailyBar> window = bars.subList(0, horizon);
            InvestRecords.DailyBar endBar = window.get(window.size() - 1);
            BigDecimal endPrice = endBar.close();
            BigDecimal returnPct = pct(endPrice.subtract(advice.triggerPrice()), advice.triggerPrice());
            BigDecimal maxRunup = BigDecimal.ZERO;
            BigDecimal maxDrawdown = BigDecimal.ZERO;
            for (InvestRecords.DailyBar bar : window) {
                BigDecimal up = pct(bar.high().subtract(advice.triggerPrice()), advice.triggerPrice());
                BigDecimal down = pct(bar.low().subtract(advice.triggerPrice()), advice.triggerPrice());
                if (up.compareTo(maxRunup) > 0) {
                    maxRunup = up;
                }
                if (down.compareTo(maxDrawdown) < 0) {
                    maxDrawdown = down;
                }
            }
            boolean correct = isCorrect(advice.action(), returnPct);
            adviceRepository.upsertEval(advice.id(), horizon, endBar.tradeDate(), endPrice, returnPct,
                    maxRunup, maxDrawdown, correct);
            createdHorizons++;
        }
        boolean allHorizons = adviceRepository.listEvals(advice.id()).stream()
                .map(InvestRecords.AdviceEval::horizonDays).distinct().count() >= HORIZONS.size();
        boolean stale = LocalDate.now(ZoneId.of("Asia/Shanghai")).isAfter(triggerDate.plusDays(35));
        if (allHorizons || stale) {
            adviceRepository.markEvaluated(advice.id());
            return true;
        }
        return createdHorizons > 0;
    }

    /** 方向判定：BUY 看涨；SELL/AVOID 看跌；HOLD/WATCH 看震荡（±5% 内算正确）。 */
    static boolean isCorrect(String action, BigDecimal returnPct) {
        return switch (action) {
            case "BUY" -> returnPct.signum() > 0;
            case "SELL", "AVOID" -> returnPct.signum() < 0;
            default -> returnPct.abs().compareTo(SIDEWAYS_BAND) <= 0;
        };
    }

    private static BigDecimal pct(BigDecimal delta, BigDecimal base) {
        return delta.multiply(BigDecimal.valueOf(100)).divide(base, 2, RoundingMode.HALF_UP);
    }
}
