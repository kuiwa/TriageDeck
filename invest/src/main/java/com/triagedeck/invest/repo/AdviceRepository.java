package com.triagedeck.invest.repo;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class AdviceRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public AdviceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public InvestRecords.Advice insertAdvice(String ownerId, String symbol, String triggerType,
                                             UUID triggerRuleId, BigDecimal triggerPrice,
                                             String quoteSnapshot, String ruleSnapshot,
                                             String contextSnapshot, String systemPromptSnapshot,
                                             String userPromptSnapshot, String dataQuality,
                                             UUID promptVersionId, UUID iterationId, String action,
                                             BigDecimal confidence, String summary, String reasons,
                                             String risks, String model, String longTermView,
                                             String midTermView, String shortTermView) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_advice (id, owner_id, symbol, trigger_type, trigger_rule_id, "
                        + "trigger_price, quote_snapshot, rule_snapshot, context_snapshot, "
                        + "system_prompt_snapshot, user_prompt_snapshot, data_quality, prompt_version_id, "
                        + "iteration_id, action, confidence, summary, reasons, risks, model, "
                        + "long_term_view, mid_term_view, short_term_view) "
                        + "values (?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), cast(? as jsonb), "
                        + "?, ?, cast(? as jsonb), ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, "
                        + "?, ?, ?)",
                id, ownerId, symbol, triggerType, triggerRuleId, triggerPrice, quoteSnapshot, ruleSnapshot,
                contextSnapshot, systemPromptSnapshot, userPromptSnapshot, dataQuality, promptVersionId,
                iterationId, action, confidence, summary, reasons, risks, model, longTermView,
                midTermView, shortTermView);
        return findAdvice(ownerId, id).orElseThrow();
    }

    public List<InvestRecords.Advice> listAdvice(String ownerId, String symbol, int limit) {
        if (symbol == null || symbol.isBlank()) {
            return jdbc.query("select * from invest_advice where owner_id = ? order by created_at desc limit ?",
                    (rs, n) -> mapAdvice(rs), ownerId, limit);
        }
        return jdbc.query("select * from invest_advice where owner_id = ? and symbol = ? "
                        + "order by created_at desc limit ?",
                (rs, n) -> mapAdvice(rs), ownerId, symbol, limit);
    }

    public Optional<InvestRecords.Advice> findAdvice(String ownerId, UUID id) {
        return jdbc.query("select * from invest_advice where owner_id = ? and id = ?",
                (rs, n) -> mapAdvice(rs), ownerId, id).stream().findFirst();
    }

    public List<InvestRecords.Advice> listAdviceInRange(String ownerId, Instant from, Instant to) {
        return jdbc.query("select * from invest_advice where owner_id = ? and created_at between ? and ? "
                        + "order by created_at",
                (rs, n) -> mapAdvice(rs), ownerId, ts(from), ts(to));
    }

    public List<InvestRecords.Advice> listPendingForEval(int limit) {
        return jdbc.query("select * from invest_advice where eval_status = 'PENDING' "
                        + "order by created_at limit ?", (rs, n) -> mapAdvice(rs), limit);
    }

    public void updateFeedback(String ownerId, UUID id, String label, String note) {
        jdbc.update("update invest_advice set human_label = ?, feedback_note = ? where owner_id = ? and id = ?",
                label, note, ownerId, id);
    }

    public void markEvaluated(UUID id) {
        jdbc.update("update invest_advice set eval_status = 'EVALUATED' where id = ?", id);
    }

    public void upsertEval(UUID adviceId, int horizonDays, LocalDate evalDate, BigDecimal endPrice,
                           BigDecimal returnPct, BigDecimal maxRunupPct, BigDecimal maxDrawdownPct,
                           boolean correct) {
        jdbc.update("insert into invest_advice_eval (advice_id, horizon_days, eval_date, end_price, "
                        + "return_pct, max_runup_pct, max_drawdown_pct, correct) values (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "on conflict (advice_id, horizon_days) do update set eval_date = excluded.eval_date, "
                        + "end_price = excluded.end_price, return_pct = excluded.return_pct, "
                        + "max_runup_pct = excluded.max_runup_pct, max_drawdown_pct = excluded.max_drawdown_pct, "
                        + "correct = excluded.correct",
                adviceId, horizonDays, evalDate, endPrice, returnPct, maxRunupPct, maxDrawdownPct, correct);
    }

    public List<InvestRecords.AdviceEval> listEvals(UUID adviceId) {
        return jdbc.query("select advice_id, horizon_days, eval_date, end_price, return_pct, max_runup_pct, "
                        + "max_drawdown_pct, correct, created_at from invest_advice_eval "
                        + "where advice_id = ? order by horizon_days",
                (rs, n) -> mapEval(rs), adviceId);
    }

    public Optional<InvestRecords.AdviceEval> findEval(UUID adviceId, int horizonDays) {
        return jdbc.query("select advice_id, horizon_days, eval_date, end_price, return_pct, max_runup_pct, "
                        + "max_drawdown_pct, correct, created_at from invest_advice_eval "
                        + "where advice_id = ? and horizon_days = ?",
                (rs, n) -> mapEval(rs), adviceId, horizonDays).stream().findFirst();
    }

    private InvestRecords.Advice mapAdvice(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Advice(uuid(rs, "id"), rs.getString("symbol"),
                rs.getString("trigger_type"), uuid(rs, "trigger_rule_id"), dec(rs, "trigger_price"),
                rs.getString("quote_snapshot"), rs.getString("rule_snapshot"),
                rs.getString("context_snapshot"), rs.getString("system_prompt_snapshot"),
                rs.getString("user_prompt_snapshot"), rs.getString("data_quality"),
                uuid(rs, "prompt_version_id"), uuid(rs, "iteration_id"), rs.getString("action"),
                dec(rs, "confidence"), rs.getString("summary"), rs.getString("reasons"),
                rs.getString("risks"), rs.getString("model"), rs.getString("long_term_view"),
                rs.getString("mid_term_view"), rs.getString("short_term_view"),
                rs.getString("eval_status"), rs.getString("human_label"),
                rs.getString("feedback_note"), instant(rs, "created_at"));
    }

    private InvestRecords.AdviceEval mapEval(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.AdviceEval(uuid(rs, "advice_id"), rs.getInt("horizon_days"),
                localDate(rs, "eval_date"), dec(rs, "end_price"), dec(rs, "return_pct"),
                dec(rs, "max_runup_pct"), dec(rs, "max_drawdown_pct"), rs.getBoolean("correct"),
                instant(rs, "created_at"));
    }
}
