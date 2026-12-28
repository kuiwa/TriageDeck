package com.triagedeck.invest.repo;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class RuleRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public RuleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<InvestRecords.Rule> list(String ownerId) {
        return jdbc.query("select id, owner_id, symbol, rule_type, threshold, enabled, cooldown_seconds, ai_enabled, "
                        + "last_triggered_at, created_at, updated_at from invest_alert_rule "
                        + "where owner_id = ? order by created_at desc",
                (rs, n) -> map(rs), ownerId);
    }

    public Optional<InvestRecords.Rule> find(String ownerId, UUID id) {
        return jdbc.query("select id, owner_id, symbol, rule_type, threshold, enabled, cooldown_seconds, ai_enabled, "
                        + "last_triggered_at, created_at, updated_at from invest_alert_rule "
                        + "where owner_id = ? and id = ?", (rs, n) -> map(rs), ownerId, id).stream().findFirst();
    }

    public InvestRecords.Rule insert(String ownerId, String symbol, String ruleType, BigDecimal threshold,
                                     boolean enabled, int cooldownSeconds, boolean aiEnabled) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_alert_rule (id, owner_id, symbol, rule_type, threshold, enabled, "
                        + "cooldown_seconds, ai_enabled) values (?, ?, ?, ?, ?, ?, ?, ?)",
                id, ownerId, symbol, ruleType, threshold, enabled, cooldownSeconds, aiEnabled);
        return find(ownerId, id).orElseThrow();
    }

    public int update(String ownerId, UUID id, String symbol, String ruleType, BigDecimal threshold,
                      boolean enabled, int cooldownSeconds, boolean aiEnabled) {
        return jdbc.update("update invest_alert_rule set symbol = ?, rule_type = ?, threshold = ?, enabled = ?, "
                        + "cooldown_seconds = ?, ai_enabled = ?, updated_at = now() "
                        + "where owner_id = ? and id = ?",
                symbol, ruleType, threshold, enabled, cooldownSeconds, aiEnabled, ownerId, id);
    }

    public int updateByProposal(String ownerId, UUID id, BigDecimal threshold, Integer cooldownSeconds,
                                Boolean enabled, Boolean aiEnabled) {
        return jdbc.update("update invest_alert_rule set threshold = coalesce(?, threshold), "
                        + "cooldown_seconds = coalesce(?, cooldown_seconds), enabled = coalesce(?, enabled), "
                        + "ai_enabled = coalesce(?, ai_enabled), updated_at = now() "
                        + "where owner_id = ? and id = ?",
                threshold, cooldownSeconds, enabled, aiEnabled, ownerId, id);
    }

    public int delete(String ownerId, UUID id) {
        return jdbc.update("delete from invest_alert_rule where owner_id = ? and id = ?", ownerId, id);
    }

    public List<InvestRecords.Rule> listEnabled() {
        return jdbc.query("select id, owner_id, symbol, rule_type, threshold, enabled, cooldown_seconds, ai_enabled, "
                        + "last_triggered_at, created_at, updated_at from invest_alert_rule where enabled = true",
                (rs, n) -> map(rs));
    }

    /** 单语句原子冷却去重：更新成功（返回 1）才允许触发。 */
    public int tryTrigger(UUID id, int cooldownSeconds) {
        return jdbc.update("update invest_alert_rule set last_triggered_at = now(), updated_at = now() "
                        + "where id = ? and enabled = true "
                        + "and (last_triggered_at is null or last_triggered_at < now() - (? * interval '1 second'))",
                id, Math.max(cooldownSeconds, 0));
    }

    private InvestRecords.Rule map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Rule(uuid(rs, "id"), rs.getString("owner_id"), rs.getString("symbol"), rs.getString("rule_type"),
                dec(rs, "threshold"), rs.getBoolean("enabled"), rs.getInt("cooldown_seconds"),
                rs.getBoolean("ai_enabled"), instant(rs, "last_triggered_at"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }
}
