import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage, type IterationView, type ProposalView } from "../api";
import {
  actionLabel, asArray, asRecord, fmtNum, fmtPct, fmtTime, prettyJson, safeParseJson,
  textOf, toneClass,
} from "../util";

function toIsoOrUndefined(local: string): string | undefined {
  if (!local.trim()) return undefined;
  const date = new Date(local);
  return Number.isNaN(date.getTime()) ? undefined : date.toISOString();
}

export function IterationPage() {
  const queryClient = useQueryClient();
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const [note, setNote] = useState("");
  const [message, setMessage] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);

  const iterations = useQuery({ queryKey: ["invest", "iterations"], queryFn: () => investApi.iterations() });
  useEffect(() => {
    if (!selectedId && iterations.data && iterations.data.length > 0) {
      setSelectedId(iterations.data[0].id);
    }
  }, [iterations.data, selectedId]);

  const detail = useQuery({
    queryKey: ["invest", "iteration", selectedId],
    queryFn: () => investApi.iteration(selectedId ?? ""),
    enabled: !!selectedId,
  });

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ["invest", "iterations"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "iteration", selectedId] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "ai-setting"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "prompts"] });
    void queryClient.invalidateQueries({ queryKey: ["invest", "rules"] });
  };

  const create = useMutation({
    mutationFn: () => investApi.createIteration({
      from: toIsoOrUndefined(from), to: toIsoOrUndefined(to), note: note.trim(),
    }),
    onSuccess: (result) => {
      setMessage("LLM 已完成复盘并生成提案，请逐条决策");
      setSelectedId(result.id);
      setNote("");
      refresh();
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  const runAction = useMutation({
    mutationFn: async (action: "apply" | "rollback" | "retro") => {
      if (!selectedId) throw new Error("未选择迭代");
      if (action === "apply") return investApi.applyIteration(selectedId);
      if (action === "rollback") return investApi.rollbackIteration(selectedId);
      return investApi.retroIteration(selectedId);
    },
    onSuccess: (result) => {
      setMessage(result.status === "CLOSED" ? "已回滚并关闭本次迭代" : "操作完成");
      refresh();
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  return (
    <div className="inv-page">
      <section className="inv-card inv-iteration-create">
        <div className="inv-card-head">
          <div>
            <h2>LLM 迭代复盘</h2>
            <p className="inv-muted inv-small">
              LLM 基于历史建议、实际结果与人工反馈诊断问题，给出提示词/规则调整提案；由你逐条决策后应用，再观察效果并复盘
            </p>
          </div>
        </div>
        <div className="inv-form-row">
          <label className="inv-inline-label">开始时间（留空=30 天前）
            <input className="inv-input" type="datetime-local" value={from} onChange={(e) => setFrom(e.target.value)} />
          </label>
          <label className="inv-inline-label">结束时间（留空=现在）
            <input className="inv-input" type="datetime-local" value={to} onChange={(e) => setTo(e.target.value)} />
          </label>
          <input className="inv-input inv-grow" placeholder="想重点复盘什么（可选，仅作为数据）" value={note}
            onChange={(e) => setNote(e.target.value)} />
          <button type="button" className="inv-btn inv-btn-primary" disabled={create.isPending}
            onClick={() => create.mutate()}>{create.isPending ? "LLM 诊断中…" : "发起复盘并生成提案"}</button>
        </div>
        {message && <p className="inv-hint">{message}</p>}
      </section>

      <div className="inv-iteration-layout">
        <aside className="inv-card inv-iteration-sidebar">
          <h3>历次迭代</h3>
          {iterations.isError && <p className="inv-error">{investErrorMessage(iterations.error)}</p>}
          {(iterations.data ?? []).map((item) => (
            <button key={item.id} type="button"
              className={`inv-iteration-item${selectedId === item.id ? " active" : ""}`}
              onClick={() => setSelectedId(item.id)}>
              <strong>{item.title}</strong>
              <span className="inv-muted inv-small">{fmtTime(item.createdAt)} · {item.sampleCount} 条样本</span>
              <span className={`inv-status inv-status-${item.status.toLowerCase()}`}>{item.status}</span>
            </button>
          ))}
          {(iterations.data ?? []).length === 0 && <div className="inv-empty inv-empty-sm">暂无迭代记录</div>}
        </aside>

        <section className="inv-iteration-detail">
          {detail.isLoading && <div className="inv-card inv-loading">加载迭代详情…</div>}
          {detail.isError && <div className="inv-card inv-error">{investErrorMessage(detail.error)}</div>}
          {detail.data && (
            <IterationDetail
              iteration={detail.data}
              onAction={(action) => runAction.mutate(action)}
              actionPending={runAction.isPending}
              onMessage={setMessage}
              onRefresh={refresh}
            />
          )}
          {!selectedId && <div className="inv-card inv-empty">在左侧选择一次迭代，或发起新的复盘。</div>}
        </section>
      </div>
    </div>
  );
}

function IterationDetail({ iteration, onAction, actionPending, onMessage, onRefresh }: {
  iteration: IterationView;
  onAction: (action: "apply" | "rollback" | "retro") => void;
  actionPending: boolean;
  onMessage: (message: string) => void;
  onRefresh: () => void;
}) {
  const diagnosis = asRecord(safeParseJson(iteration.llmDiagnosis));
  const patterns = asArray(diagnosis.patterns);
  const retro = asRecord(safeParseJson(iteration.llmRetro));
  const baseline = asRecord(safeParseJson(iteration.metricsBaseline));
  const followup = asRecord(safeParseJson(iteration.metricsFollowup));
  const acceptedCount = iteration.proposals.filter((p) => p.status === "ACCEPTED" || p.status === "EDITED").length;

  return (
    <>
      <div className="inv-card">
        <div className="inv-card-head">
          <div>
            <h2>{iteration.title}</h2>
            <p className="inv-muted inv-small">
              {fmtTime(iteration.scopeFrom)} ~ {fmtTime(iteration.scopeTo)} · {iteration.sampleCount} 条样本 · 状态 {iteration.status}
            </p>
          </div>
          <div className="inv-action-group">
            {(iteration.status === "REVIEWING" || iteration.status === "DRAFT") && (
              <button type="button" className="inv-btn inv-btn-primary" disabled={actionPending || acceptedCount === 0}
                onClick={() => onAction("apply")}>应用已接受提案（{acceptedCount}）</button>
            )}
            {iteration.status === "APPLIED" && (
              <>
                <button type="button" className="inv-btn inv-btn-primary" disabled={actionPending} onClick={() => onAction("retro")}>LLM 复盘评论</button>
                <button type="button" className="inv-btn inv-btn-ghost" disabled={actionPending} onClick={() => onAction("rollback")}>回滚本次迭代</button>
              </>
            )}
          </div>
        </div>
        {iteration.note && <p className="inv-muted">备注：{iteration.note}</p>}
        {iteration.appliedAt && (
          <p className="inv-hint">应用于 {fmtTime(iteration.appliedAt)} · 观察期至 {fmtTime(iteration.followupDueAt)}</p>
        )}
      </div>

      <div className="inv-card">
        <h3>LLM 诊断</h3>
        <p className="inv-diagnosis-text">{textOf(diagnosis, "diagnosis", "（无诊断）")}</p>
        {textOf(diagnosis, "summary") && <p className="inv-muted">{textOf(diagnosis, "summary")}</p>}
        {patterns.length > 0 && (
          <div className="inv-pattern-grid">
            {patterns.map((item, index) => {
              const record = asRecord(item);
              return (
                <div key={index} className="inv-pattern-card">
                  <strong>{textOf(record, "pattern", "问题模式")}</strong>
                  <span className="inv-tag">样本 {String(record.count ?? "?")}</span>
                </div>
              );
            })}
          </div>
        )}
      </div>

      <div className="inv-card">
        <div className="inv-card-head">
          <h3>调整提案</h3>
          <span className="inv-muted inv-small">LLM 只提建议，应用与回滚均由你确认；最多 3 条，应用后自动保留旧版本/旧规则快照</span>
        </div>
        {iteration.proposals.length === 0 && <div className="inv-empty inv-empty-sm">本次模型未给出可执行提案</div>}
        {iteration.proposals.map((proposal) => (
          <ProposalCard key={proposal.id} iterationId={iteration.id} proposal={proposal}
            locked={iteration.status !== "REVIEWING" && iteration.status !== "DRAFT"}
            onMessage={onMessage} onRefresh={onRefresh} />
        ))}
      </div>

      <div className="inv-two-col">
        <div className="inv-card">
          <h3>基线指标（复盘窗口）</h3>
          <MetricsBlock metrics={baseline} groups={iteration.baselineByAction} />
        </div>
        <div className="inv-card">
          <h3>后续指标（应用后）</h3>
          {Object.keys(followup).length === 0
            ? <p className="inv-muted inv-small">尚无后续评估数据；应用后到达观察期并积累样本再复盘。</p>
            : <MetricsBlock metrics={followup} groups={[]} />}
        </div>
      </div>

      {Object.keys(retro).length > 0 && (
        <div className="inv-card inv-retro-card">
          <div className="inv-card-head">
            <h3>LLM 复盘评论</h3>
            <span className="inv-tag">{textOf(retro, "verdict", "INCONCLUSIVE")}</span>
          </div>
          <p className="inv-diagnosis-text">{textOf(retro, "comment", "（无评论）")}</p>
          {textOf(retro, "metricNotes") && <p className="inv-muted inv-small">指标说明：{textOf(retro, "metricNotes")}</p>}
          {asArray(retro.nextSteps).length > 0 && (
            <ul className="inv-bullets">
              {asArray(retro.nextSteps).map((step, index) => <li key={index}>{String(step)}</li>)}
            </ul>
          )}
        </div>
      )}

      {iteration.samples.length > 0 && (
        <div className="inv-card">
          <h3>复盘样本（{iteration.samples.length}）</h3>
          <div className="inv-sample-list">
            {iteration.samples.slice(0, 12).map((sample) => (
              <div key={sample.id} className="inv-sample-row">
                <span className={`inv-action inv-action-${sample.action.toLowerCase()}`}>{actionLabel(sample.action)}</span>
                <div>
                  <strong>{sample.symbol} · {fmtTime(sample.createdAt)}</strong>
                  <p className="inv-muted inv-small">{sample.summary}</p>
                </div>
                <div className="inv-sample-eval">
                  {sample.evals.map((e) => (
                    <span key={e.horizonDays} className={e.correct ? "inv-up" : "inv-down"}>
                      T+{e.horizonDays} {fmtPct(e.returnPct)}
                    </span>
                  ))}
                  {sample.humanLabel && <span className="inv-tag">人工 {sample.humanLabel}</span>}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </>
  );
}

function MetricsBlock({ metrics, groups }: {
  metrics: Record<string, unknown>;
  groups: { key: string; sampleCount: number; winRatePct: number; avgReturnPct: number; avgMaxDrawdownPct: number }[];
}) {
  const sampleCount = typeof metrics.sampleCount === "number" ? metrics.sampleCount : 0;
  const winRate = typeof metrics.overallWinRatePct === "number" ? metrics.overallWinRatePct : 0;
  const avgReturn = typeof metrics.overallAvgReturnPct === "number" ? metrics.overallAvgReturnPct : 0;
  const actionGroups = Array.isArray(metrics.byAction) ? metrics.byAction : groups;
  return (
    <>
      <div className="inv-mini-kpis">
        <div><span>样本数</span><strong>{sampleCount}</strong></div>
        <div><span>胜率</span><strong>{fmtNum(winRate, 1)}%</strong></div>
        <div><span>平均收益</span><strong className={toneClass(avgReturn)}>{fmtPct(avgReturn)}</strong></div>
      </div>
      {actionGroups.length > 0 && (
        <div className="inv-metric-groups">
          {actionGroups.map((group) => {
            const record = asRecord(group);
            const key = textOf(record, "key", "ALL");
            const count = typeof record.sampleCount === "number" ? record.sampleCount : 0;
            const rate = typeof record.winRatePct === "number" ? record.winRatePct : 0;
            const ret = typeof record.avgReturnPct === "number" ? record.avgReturnPct : 0;
            return (
              <div key={key} className="inv-metric-row">
                <span className="inv-tag">{key === "BUY" || key === "SELL" || key === "HOLD" || key === "WATCH" || key === "AVOID" ? actionLabel(key) : key}</span>
                <span>{count} 样本</span>
                <span>胜率 {fmtNum(rate, 1)}%</span>
                <span className={toneClass(ret)}>{fmtPct(ret)}</span>
              </div>
            );
          })}
        </div>
      )}
    </>
  );
}

function ProposalCard({ iterationId, proposal, locked, onMessage, onRefresh }: {
  iterationId: string;
  proposal: ProposalView;
  locked: boolean;
  onMessage: (message: string) => void;
  onRefresh: () => void;
}) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState(prettyJson(proposal.proposedValue));
  useEffect(() => { setDraft(prettyJson(proposal.proposedValue)); }, [proposal.proposedValue]);

  const decide = useMutation({
    mutationFn: (payload: { status: string; value?: unknown }) =>
      investApi.decideProposal(iterationId, proposal.id, payload.status, payload.value),
    onSuccess: () => { setEditing(false); onMessage("提案决策已保存"); onRefresh(); },
    onError: (err) => onMessage(investErrorMessage(err)),
  });
  const submitEdit = () => {
    const parsed = safeParseJson(draft);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      onMessage("修改后的提案必须是 JSON 对象");
      return;
    }
    decide.mutate({ status: "EDITED", value: parsed });
  };

  return (
    <div className={`inv-proposal inv-proposal-${proposal.status.toLowerCase()}`}>
      <div className="inv-proposal-head">
        <span className={`inv-tag ${proposal.changeType === "PROMPT" ? "inv-tag-accent" : "inv-tag-warn"}`}>
          {proposal.changeType === "PROMPT" ? "提示词调整" : "规则调整"}
        </span>
        <span className="inv-status">{proposal.status}</span>
        <span className="inv-muted inv-small">置信 {fmtNum(proposal.confidence, 2)}</span>
        {proposal.targetId && <span className="inv-symbol">目标 {proposal.targetId}</span>}
      </div>
      <div className="inv-proposal-json">
        <div>
          <h4>当前值</h4>
          <pre className="inv-pre">{prettyJson(proposal.currentValue)}</pre>
        </div>
        <div>
          <h4>建议值</h4>
          {editing ? (
            <textarea className="inv-textarea" rows={8} value={draft} onChange={(e) => setDraft(e.target.value)} />
          ) : (
            <pre className="inv-pre">{prettyJson(proposal.proposedValue)}</pre>
          )}
        </div>
      </div>
      <div className="inv-proposal-reason">
        <p><strong>理由：</strong>{proposal.rationale || "—"}</p>
        <p><strong>预期效果：</strong>{proposal.expectedEffect || "—"}</p>
        <p><strong>风险：</strong>{proposal.risk || "—"}</p>
      </div>
      {!locked && (
        <div className="inv-action-group">
          {editing ? (
            <>
              <button type="button" className="inv-btn inv-btn-primary inv-btn-sm" onClick={submitEdit}>保存修改并接受</button>
              <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" onClick={() => setEditing(false)}>取消</button>
            </>
          ) : (
            <>
              <button type="button" className="inv-btn inv-btn-primary inv-btn-sm" onClick={() => decide.mutate({ status: "ACCEPTED" })}>接受</button>
              <button type="button" className="inv-btn inv-btn-sm" onClick={() => setEditing(true)}>修改</button>
              <button type="button" className="inv-btn inv-btn-ghost inv-btn-sm" onClick={() => decide.mutate({ status: "REJECTED" })}>拒绝</button>
            </>
          )}
        </div>
      )}
      {proposal.appliedAt && <p className="inv-hint">已于 {fmtTime(proposal.appliedAt)} 应用</p>}
    </div>
  );
}
