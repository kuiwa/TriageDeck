package com.triagedeck.invest.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.TradingSession;
import com.triagedeck.invest.repo.AdviceRepository;
import com.triagedeck.invest.repo.IterationRepository;
import com.triagedeck.invest.repo.PortfolioRepository;
import com.triagedeck.invest.repo.SettingsRepository;

/** 每日定时总结、自动迭代复盘与到期复盘评论（LLM 调用均在事务外，单用户失败隔离）。 */
@Service
public class InvestScheduler {

    private static final Logger log = LoggerFactory.getLogger(InvestScheduler.class);
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private final Map<String, LocalDate> dailySummaryDone = new ConcurrentHashMap<>();

    private final SettingsRepository settingsRepository;
    private final PortfolioRepository portfolioRepository;
    private final AdviceRepository adviceRepository;
    private final IterationRepository iterationRepository;
    private final AdviceService adviceService;
    private final IterationService iterationService;

    public InvestScheduler(SettingsRepository settingsRepository, PortfolioRepository portfolioRepository,
                           AdviceRepository adviceRepository, IterationRepository iterationRepository,
                           AdviceService adviceService, IterationService iterationService) {
        this.settingsRepository = settingsRepository;
        this.portfolioRepository = portfolioRepository;
        this.adviceRepository = adviceRepository;
        this.iterationRepository = iterationRepository;
        this.adviceService = adviceService;
        this.iterationService = iterationService;
    }

    @Scheduled(fixedDelayString = "${app.invest.daily-summary-check-interval:30s}")
    public void dailySummary() {
        ZonedDateTime now = ZonedDateTime.now(TradingSession.ZONE);
        if (now.getDayOfWeek().getValue() >= 6) {
            return;
        }
        LocalDate today = now.toLocalDate();
        String hhmm = now.format(HH_MM);
        for (InvestRecords.AiSetting setting : settingsRepository.listAllSettings()) {
            if (!setting.enabled() || !setting.dailySummaryEnabled()
                    || !hhmm.equals(setting.dailySummaryTime())) {
                continue;
            }
            String key = setting.ownerId() + ":" + today;
            if (dailySummaryDone.putIfAbsent(key, today) != null) {
                continue;
            }
            try {
                List<InvestRecords.Position> positions = portfolioRepository.listPositions(setting.ownerId());
                int generated = 0;
                for (InvestRecords.Position position : positions.stream().limit(5).toList()) {
                    adviceService.generate(setting.ownerId(), position.symbol(), "DAILY", null, null,
                            "每日定时总结");
                    generated++;
                }
                log.info("action=invest_daily_summary owner={} positions={} generated={}",
                        setting.ownerId(), positions.size(), generated);
            } catch (Exception exception) {
                log.warn("action=invest_daily_summary_failed owner={} error={}",
                        setting.ownerId(), exception.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(cron = "0 5 9 * * MON", zone = "Asia/Shanghai")
    public void autoIterationReview() {
        Instant now = Instant.now();
        Instant from = now.minusSeconds(30L * 24 * 3600);
        for (InvestRecords.AiSetting setting : settingsRepository.listAllSettings()) {
            if (!setting.enabled() || !setting.autoIterationReview()) {
                continue;
            }
            try {
                List<InvestRecords.Iteration> history = iterationRepository.listIterations(setting.ownerId());
                if (!history.isEmpty() && history.get(0).createdAt().isAfter(now.minusSeconds(6L * 24 * 3600))) {
                    continue;
                }
                long evaluated = adviceRepository.listAdviceInRange(setting.ownerId(), from, now).stream()
                        .filter(a -> "EVALUATED".equals(a.evalStatus())).count();
                if (evaluated == 0) {
                    continue;
                }
                InvestRequests.IterationCreateRequest request = new InvestRequests.IterationCreateRequest(
                        from, now, "自动复盘（已评估样本 " + evaluated + " 条）");
                iterationService.create(setting.ownerId(), request, "AUTO");
                log.info("action=invest_auto_iteration owner={} samples={}", setting.ownerId(), evaluated);
            } catch (Exception exception) {
                log.warn("action=invest_auto_iteration_failed owner={} error={}",
                        setting.ownerId(), exception.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(cron = "0 10 16 * * MON-FRI", zone = "Asia/Shanghai")
    public void dueFollowupRetro() {
        for (InvestRecords.Iteration iteration : iterationRepository.listDueFollowups()) {
            try {
                iterationService.retro(iteration.ownerId(), iteration.id());
                log.info("action=invest_followup_retro owner={} iterationId={}",
                        iteration.ownerId(), iteration.id());
            } catch (Exception exception) {
                log.warn("action=invest_followup_retro_failed iterationId={} error={}",
                        iteration.id(), exception.getClass().getSimpleName());
            }
        }
    }
}
