package com.triagedeck.invest.repo;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.triagedeck.invest.domain.InvestRecords;

@Repository
public class SettingsRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public SettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<InvestRecords.AiSetting> findSetting(String ownerId) {
        return jdbc.query("select owner_id, enabled, trigger_on_rule, auto_iteration_review, "
                        + "daily_summary_enabled, daily_summary_time, cooldown_seconds, notify_enabled, "
                        + "model_id, active_prompt_version_id, investment_horizon, risk_tolerance, "
                        + "max_single_weight_pct, max_drawdown_pct, history_years, created_at, updated_at "
                        + "from invest_ai_setting where owner_id = ?",
                (rs, n) -> mapSetting(rs), ownerId).stream().findFirst();
    }

    public InvestRecords.AiSetting ensureSetting(String ownerId) {
        jdbc.update("insert into invest_ai_setting (owner_id) values (?) on conflict (owner_id) do nothing", ownerId);
        return findSetting(ownerId).orElseThrow();
    }

    public InvestRecords.AiSetting updateSetting(String ownerId, boolean enabled, boolean triggerOnRule,
                                                  boolean autoIterationReview, boolean dailySummaryEnabled,
                                                  String dailySummaryTime, int cooldownSeconds,
                                                  boolean notifyEnabled, String modelId,
                                                  String investmentHorizon, String riskTolerance,
                                                  java.math.BigDecimal maxSingleWeightPct,
                                                  java.math.BigDecimal maxDrawdownPct, int historyYears) {
        ensureSetting(ownerId);
        jdbc.update("update invest_ai_setting set enabled = ?, trigger_on_rule = ?, "
                        + "auto_iteration_review = ?, daily_summary_enabled = ?, daily_summary_time = ?, "
                        + "cooldown_seconds = ?, notify_enabled = ?, model_id = ?, investment_horizon = ?, "
                        + "risk_tolerance = ?, max_single_weight_pct = ?, max_drawdown_pct = ?, "
                        + "history_years = ?, updated_at = now() where owner_id = ?",
                enabled, triggerOnRule, autoIterationReview, dailySummaryEnabled, dailySummaryTime,
                cooldownSeconds, notifyEnabled, modelId, investmentHorizon, riskTolerance,
                maxSingleWeightPct, maxDrawdownPct, historyYears, ownerId);
        return findSetting(ownerId).orElseThrow();
    }

    public void setActivePrompt(String ownerId, UUID promptVersionId) {
        ensureSetting(ownerId);
        jdbc.update("update invest_ai_setting set active_prompt_version_id = ?, updated_at = now() "
                + "where owner_id = ?", promptVersionId, ownerId);
    }

    public List<InvestRecords.AiSetting> listAllSettings() {
        return jdbc.query("select owner_id, enabled, trigger_on_rule, auto_iteration_review, "
                        + "daily_summary_enabled, daily_summary_time, cooldown_seconds, notify_enabled, "
                        + "model_id, active_prompt_version_id, investment_horizon, risk_tolerance, "
                        + "max_single_weight_pct, max_drawdown_pct, history_years, created_at, updated_at "
                        + "from invest_ai_setting",
                (rs, n) -> mapSetting(rs));
    }

    public List<InvestRecords.PromptVersion> listPrompts(String ownerId) {
        return jdbc.query("select id, owner_id, version_no, name, system_prompt, user_template, note, created_at "
                        + "from invest_prompt_version where owner_id = ? order by version_no desc",
                (rs, n) -> mapPrompt(rs), ownerId);
    }

    public Optional<InvestRecords.PromptVersion> findPrompt(String ownerId, UUID id) {
        return jdbc.query("select id, owner_id, version_no, name, system_prompt, user_template, note, created_at "
                        + "from invest_prompt_version where owner_id = ? and id = ?",
                (rs, n) -> mapPrompt(rs), ownerId, id).stream().findFirst();
    }

    public Optional<InvestRecords.PromptVersion> findPromptById(UUID id) {
        if (id == null) {
            return Optional.empty();
        }
        return jdbc.query("select id, owner_id, version_no, name, system_prompt, user_template, note, created_at "
                        + "from invest_prompt_version where id = ?",
                (rs, n) -> mapPrompt(rs), id).stream().findFirst();
    }

    public InvestRecords.PromptVersion insertPrompt(String ownerId, String name, String systemPrompt,
                                                    String userTemplate, String note) {
        Integer next = jdbc.queryForObject(
                "select coalesce(max(version_no), 0) + 1 from invest_prompt_version where owner_id = ?",
                Integer.class, ownerId);
        int versionNo = next == null ? 1 : next;
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_prompt_version (id, owner_id, version_no, name, system_prompt, "
                        + "user_template, note) values (?, ?, ?, ?, ?, ?, ?)",
                id, ownerId, versionNo, name, systemPrompt, userTemplate, note);
        return findPrompt(ownerId, id).orElseThrow();
    }

    public int updatePrompt(String ownerId, UUID id, String name, String systemPrompt, String userTemplate,
                            String note) {
        return jdbc.update("update invest_prompt_version set name = ?, system_prompt = ?, user_template = ?, "
                        + "note = ? where owner_id = ? and id = ?",
                name, systemPrompt, userTemplate, note, ownerId, id);
    }

    public int deletePrompt(String ownerId, UUID id) {
        jdbc.update("update invest_ai_setting set active_prompt_version_id = null "
                + "where owner_id = ? and active_prompt_version_id = ?", ownerId, id);
        return jdbc.update("delete from invest_prompt_version where owner_id = ? and id = ?", ownerId, id);
    }

    private InvestRecords.AiSetting mapSetting(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.AiSetting(rs.getString("owner_id"), rs.getBoolean("enabled"),
                rs.getBoolean("trigger_on_rule"), rs.getBoolean("auto_iteration_review"),
                rs.getBoolean("daily_summary_enabled"), rs.getString("daily_summary_time"),
                rs.getInt("cooldown_seconds"), rs.getBoolean("notify_enabled"), rs.getString("model_id"),
                uuid(rs, "active_prompt_version_id"), rs.getString("investment_horizon"),
                rs.getString("risk_tolerance"), dec(rs, "max_single_weight_pct"),
                dec(rs, "max_drawdown_pct"), rs.getInt("history_years"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private InvestRecords.PromptVersion mapPrompt(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.PromptVersion(uuid(rs, "id"), rs.getString("owner_id"),
                rs.getInt("version_no"), rs.getString("name"), rs.getString("system_prompt"),
                rs.getString("user_template"), rs.getString("note"), instant(rs, "created_at"));
    }
}
