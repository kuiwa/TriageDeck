package com.triagedeck.invest.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.triagedeck.invest.api.InvestRequests;
import com.triagedeck.invest.api.InvestViews;
import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.invest.domain.InvestRecords;
import com.triagedeck.invest.market.QuoteCollector;
import com.triagedeck.invest.market.Symbols;
import com.triagedeck.invest.provider.Quote;
import com.triagedeck.invest.repo.PortfolioRepository;
import com.triagedeck.invest.repo.RuleRepository;
import com.triagedeck.invest.repo.SettingsRepository;

@Service
public class RuleService {

    private static final Logger log = LoggerFactory.getLogger(RuleService.class);
    private static final List<String> RULE_TYPES = List.of("DAILY_CHANGE_PCT", "PRICE_ABOVE",
            "PRICE_BELOW", "PROFIT_PCT_ABOVE", "PROFIT_PCT_BELOW");

    private final RuleRepository repository;
    private final SettingsRepository settingsRepository;
    private final PortfolioRepository portfolioRepository;
    private final QuoteCollector quoteCollector;
    private final AdviceService adviceService;
    private final NotificationService notificationService;

    public RuleService(RuleRepository repository, SettingsRepository settingsRepository,
                       PortfolioRepository portfolioRepository, QuoteCollector quoteCollector,
                       AdviceService adviceService, NotificationService notificationService) {
        this.repository = repository;
        this.settingsRepository = settingsRepository;
        this.portfolioRepository = portfolioRepository;
        this.quoteCollector = quoteCollector;
        this.adviceService = adviceService;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public List<InvestViews.RuleView> list(String ownerId) {
        return repository.list(ownerId).stream().map(RuleService::toView).toList();
    }

    @Transactional
    public InvestViews.RuleView create(String ownerId, InvestRequests.RuleRequest request) {
        Validated validated = validate(request);
        return toView(repository.insert(ownerId, validated.symbol(), validated.ruleType(),
                validated.threshold(), validated.enabled(), validated.cooldownSeconds(),
                validated.aiEnabled()));
    }

    @Transactional
    public InvestViews.RuleView update(String ownerId, UUID id, InvestRequests.RuleRequest request) {
        repository.find(ownerId, id).orElseThrow(() -> InvestException.notFound("规则不存在"));
        Validated validated = validate(request);
        repository.update(ownerId, id, validated.symbol(), validated.ruleType(), validated.threshold(),
                validated.enabled(), validated.cooldownSeconds(), validated.aiEnabled());
        return toView(repository.find(ownerId, id).orElseThrow());
    }

    @Transactional
    public void delete(String ownerId, UUID id) {
        if (repository.delete(ownerId, id) == 0) {
            throw InvestException.notFound("规则不存在");
        }
    }

    /** 交易时段定时评估所有启用规则：单条失败隔离；冷却通过单语句原子更新去重；LLM/通知不在事务内。 */
    @Scheduled(fixedDelayString = "${app.invest.rule-eval-interval:15s}")
    public void scheduledEvaluate() {
        if (!com.triagedeck.invest.market.TradingSession.isTradingTime(
                java.time.ZonedDateTime.now(com.triagedeck.invest.market.TradingSession.ZONE))) {
            return;
        }
        evaluateRules();
    }

    public void evaluateRules() {
        List<InvestRecords.Rule> rules = repository.listEnabled();
        if (rules.isEmpty()) {
            return;
        }
        Map<String, Quote> quotes = new LinkedHashMap<>();
        for (Quote quote : quoteCollector.quotes(rules.stream().map(InvestRecords.Rule::symbol).distinct().toList())) {
            quotes.put(quote.symbol(), quote);
        }
        for (InvestRecords.Rule rule : rules) {
            try {
                Quote quote = quotes.get(rule.symbol());
                if (quote == null) {
                    continue;
                }
                InvestRecords.Position position = portfolioRepository.findPosition(rule.ownerId(), rule.symbol())
                        .orElse(null);
                RuleEvaluator.Result result = RuleEvaluator.evaluate(rule, quote, position);
                if (!result.triggered()) {
                    continue;
                }
                if (repository.tryTrigger(rule.id(), rule.cooldownSeconds()) != 1) {
                    continue;
                }
                InvestRecords.AiSetting setting = settingsRepository.findSetting(rule.ownerId())
                        .orElse(settingsRepository.ensureSetting(rule.ownerId()));
                if (!setting.enabled() || !setting.triggerOnRule()) {
                    continue;
                }
                log.info("action=invest_rule_triggered owner={} symbol={} ruleId={} type={}",
                        rule.ownerId(), rule.symbol(), rule.id(), rule.ruleType());
                if (rule.aiEnabled()) {
                    adviceService.generate(rule.ownerId(), rule.symbol(), "RULE", rule, quote, result.reason());
                } else if (setting.notifyEnabled()) {
                    notificationService.dispatchAdvice(rule.ownerId(), null,
                            quote.name() + " 规则触发", result.reason());
                }
            } catch (Exception exception) {
                log.warn("action=invest_rule_eval_failed ruleId={} error={}",
                        rule.id(), exception.getClass().getSimpleName());
            }
        }
    }

    private Validated validate(InvestRequests.RuleRequest request) {
        if (request == null) {
            throw InvestException.validation("请求体不能为空");
        }
        String symbol = Symbols.normalize(request.symbol());
        String ruleType = request.ruleType() == null ? "" : request.ruleType().trim().toUpperCase();
        if (!RULE_TYPES.contains(ruleType)) {
            throw InvestException.validation("规则类型非法");
        }
        if (request.threshold() == null) {
            throw InvestException.validation("阈值不能为空");
        }
        int cooldown = request.cooldownSeconds() == null ? 3600 : request.cooldownSeconds();
        if (cooldown < 0 || cooldown > 7 * 24 * 3600) {
            throw InvestException.validation("冷却时间需在 0 到 604800 秒之间");
        }
        boolean enabled = request.enabled() == null || request.enabled();
        boolean aiEnabled = request.aiEnabled() == null || request.aiEnabled();
        return new Validated(symbol, ruleType, request.threshold(), enabled, cooldown, aiEnabled);
    }

    private static InvestViews.RuleView toView(InvestRecords.Rule rule) {
        return new InvestViews.RuleView(rule.id(), rule.symbol(), rule.ruleType(), rule.threshold(),
                rule.enabled(), rule.cooldownSeconds(), rule.aiEnabled(), rule.lastTriggeredAt(),
                rule.createdAt(), rule.updatedAt());
    }

    private record Validated(String symbol, String ruleType, BigDecimal threshold, boolean enabled,
                             int cooldownSeconds, boolean aiEnabled) {
    }
}
