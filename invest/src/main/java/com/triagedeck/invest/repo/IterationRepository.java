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
public class IterationRepository extends InvestRepoSupport {

    private final JdbcTemplate jdbc;

    public IterationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public InvestRecords.Iteration insertIteration(String ownerId, String title, Instant scopeFrom,
                                                   Instant scopeTo, String triggerType, String status,
                                                   int sampleCount, String note, String baseline,
                                                   String diagnosis) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_iteration (id, owner_id, title, scope_from, scope_to, trigger_type, "
                        + "status, sample_count, note, metrics_baseline, llm_diagnosis) "
                        + "values (?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb))",
                id, ownerId, title, ts(scopeFrom), ts(scopeTo), triggerType, status, sampleCount, note,
                baseline, diagnosis);
        return findIteration(ownerId, id).orElseThrow();
    }

    public Optional<InvestRecords.Iteration> findIteration(String ownerId, UUID id) {
        return jdbc.query("select * from invest_iteration where owner_id = ? and id = ?",
                (rs, n) -> mapIteration(rs), ownerId, id).stream().findFirst();
    }

    public List<InvestRecords.Iteration> listIterations(String ownerId) {
        return jdbc.query("select * from invest_iteration where owner_id = ? order by created_at desc",
                (rs, n) -> mapIteration(rs), ownerId);
    }

    public Optional<UUID> latestAppliedIterationId(String ownerId) {
        return jdbc.queryForList("select id from invest_iteration where owner_id = ? and status = 'APPLIED' "
                        + "order by applied_at desc nulls last, created_at desc limit 1", UUID.class, ownerId)
                .stream().findFirst();
    }

    public List<InvestRecords.Iteration> listDueFollowups() {
        return jdbc.query("select * from invest_iteration where status = 'APPLIED' and applied_at is not null "
                        + "and followup_due_at is not null and followup_due_at <= now() "
                        + "and (llm_retro is null or llm_retro = '{}'::jsonb) limit 20",
                (rs, n) -> mapIteration(rs));
    }

    public void updateStatus(String ownerId, UUID id, String status) {
        jdbc.update("update invest_iteration set status = ?, updated_at = now() where owner_id = ? and id = ?",
                status, ownerId, id);
    }

    public void markApplied(String ownerId, UUID id, Instant appliedAt, Instant followupDueAt,
                            String baseline) {
        jdbc.update("update invest_iteration set status = 'APPLIED', applied_at = ?, followup_due_at = ?, "
                        + "metrics_baseline = cast(? as jsonb), updated_at = now() where owner_id = ? and id = ?",
                ts(appliedAt), ts(followupDueAt), baseline, ownerId, id);
    }

    public void updateMetricsFollowup(String ownerId, UUID id, String followup) {
        jdbc.update("update invest_iteration set metrics_followup = cast(? as jsonb), updated_at = now() "
                + "where owner_id = ? and id = ?", followup, ownerId, id);
    }

    public void updateRetro(String ownerId, UUID id, String retro) {
        jdbc.update("update invest_iteration set llm_retro = cast(? as jsonb), updated_at = now() "
                + "where owner_id = ? and id = ?", retro, ownerId, id);
    }

    public InvestRecords.Proposal insertProposal(UUID iterationId, String ownerId, String changeType,
                                                 UUID targetId, String currentValue, String proposedValue,
                                                 String rationale, String expectedEffect, String risk,
                                                 BigDecimal confidence) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into invest_iteration_proposal (id, iteration_id, owner_id, change_type, target_id, "
                        + "current_value, proposed_value, rationale, expected_effect, risk, confidence) "
                        + "values (?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?, ?, ?)",
                id, iterationId, ownerId, changeType, targetId, currentValue, proposedValue, rationale,
                expectedEffect, risk, confidence);
        return findProposal(iterationId, id).orElseThrow();
    }

    public Optional<InvestRecords.Proposal> findProposal(UUID iterationId, UUID proposalId) {
        return jdbc.query("select * from invest_iteration_proposal where iteration_id = ? and id = ?",
                (rs, n) -> mapProposal(rs), iterationId, proposalId).stream().findFirst();
    }

    public List<InvestRecords.Proposal> listProposals(UUID iterationId) {
        return jdbc.query("select * from invest_iteration_proposal where iteration_id = ? order by created_at, id",
                (rs, n) -> mapProposal(rs), iterationId);
    }

    public int decideProposal(UUID iterationId, UUID proposalId, String status, String proposedValue) {
        if (proposedValue == null) {
            return jdbc.update("update invest_iteration_proposal set status = ?, decided_at = now() "
                    + "where iteration_id = ? and id = ?", status, iterationId, proposalId);
        }
        return jdbc.update("update invest_iteration_proposal set status = ?, decided_at = now(), "
                        + "proposed_value = cast(? as jsonb) where iteration_id = ? and id = ?",
                status, proposedValue, iterationId, proposalId);
    }

    public int markProposalApplied(UUID proposalId, String appliedRef) {
        return jdbc.update("update invest_iteration_proposal set applied_at = now(), "
                        + "applied_ref = cast(? as jsonb) where id = ?", appliedRef, proposalId);
    }

    private InvestRecords.Iteration mapIteration(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Iteration(uuid(rs, "id"), rs.getString("owner_id"), rs.getString("title"),
                instant(rs, "scope_from"), instant(rs, "scope_to"), rs.getString("trigger_type"),
                rs.getString("status"), rs.getInt("sample_count"), rs.getString("note"),
                rs.getString("metrics_baseline"), rs.getString("metrics_followup"),
                rs.getString("llm_diagnosis"), rs.getString("llm_retro"), instant(rs, "applied_at"),
                instant(rs, "followup_due_at"), instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private InvestRecords.Proposal mapProposal(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new InvestRecords.Proposal(uuid(rs, "id"), uuid(rs, "iteration_id"),
                rs.getString("change_type"), uuid(rs, "target_id"), rs.getString("current_value"),
                rs.getString("proposed_value"), rs.getString("rationale"), rs.getString("expected_effect"),
                rs.getString("risk"), dec(rs, "confidence"), rs.getString("status"),
                instant(rs, "decided_at"), instant(rs, "applied_at"), rs.getString("applied_ref"),
                instant(rs, "created_at"));
    }
}
