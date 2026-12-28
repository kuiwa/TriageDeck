import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { investApi, investErrorMessage, type AdviceView } from "../api";
import { actionLabel, DISCLAIMER, fmtNum, fmtPct, fmtTime, toneClass } from "../util";

export function AdvicePage() {
  const queryClient = useQueryClient();
  const [symbol, setSymbol] = useState("");
  const [note, setNote] = useState("");
  const [message, setMessage] = useState("");
  const [filterSymbol, setFilterSymbol] = useState("");

  const advice = useQuery({
    queryKey: ["invest", "advice", filterSymbol],
    queryFn: () => investApi.advice(filterSymbol.trim() || undefined),
    refetchInterval: 30000,
  });
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ["invest", "advice"] });
  const analyze = useMutation({
    mutationFn: () => investApi.analyze(symbol.trim(), note.trim()),
    onSuccess: (result) => {
      setMessage(`分析完成：${result.symbol} → ${actionLabel(result.action)}`);
      setSymbol(""); setNote(""); refresh();
    },
    onError: (err) => setMessage(investErrorMessage(err)),
  });
  const evaluate = useMutation({
    mutationFn: () => investApi.evaluateNow(),
    onSuccess: (count) => { setMessage(`已评估 ${count} 条建议（T+1/3/5/20 窗口）`); refresh(); },
    onError: (err) => setMessage(investErrorMessage(err)),
  });

  return (
    <div className="inv-page">
      <section className="inv-card">
        <div className="inv-card-head">
          <div><h2>建议与决策复盘</h2><p className="inv-muted inv-small">手动触发一次 AI 分析，或查看规则自动生成的建议与 T+1/3/5/20 结果</p></div>
        </div>
        <div className="inv-form-row">
          <input className="inv-input" placeholder="股票代码，如 600519" value={symbol} onChange={(e) => setSymbol(e.target.value)} />
          <input className="inv-input inv-grow" placeholder="补充说明（可选，仅作为数据传给模型）" value={note} onChange={(e) => setNote(e.target.value)} />
          <button type="button" className="inv-btn inv-btn-primary" disabled={!symbol.trim() || analyze.isPending} onClick={() => analyze.mutate()}>
            {analyze.isPending ? "分析中…" : "AI 分析"}
          </button>
          <button type="button" className="inv-btn" disabled={evaluate.isPending} onClick={() => evaluate.mutate()}>立即评估</button>
        </div>
        {message && <p className="inv-hint">{message}</p>}
        <div className="inv-form-row inv-filter-row">
          <input className="inv-input inv-input-sm" placeholder="按代码筛选" value={filterSymbol} onChange={(e) => setFilterSymbol(e.target.value)} />
          <span className="inv-muted inv-small">{DISCLAIMER}</span>
        </div>
      </section>

      {advice.isError && <p className="inv-error">{investErrorMessage(advice.error)}</p>}
      <div className="inv-advice-list">
        {(advice.data ?? []).map((item) => <AdviceCard key={item.id} advice={item} onMessage={setMessage} />)}
        {(advice.data ?? []).length === 0 && <div className="inv-empty">暂无建议。添加规则或手动分析一只标的。</div>}
      </div>
    </div>
  );
}

function AdviceCard({ advice, onMessage }: { advice: AdviceView; onMessage: (message: string) => void }) {
  const queryClient = useQueryClient();
  const [note, setNote] = useState(advice.feedbackNote ?? "");
  const feedback = useMutation({
    mutationFn: (label: string) => investApi.feedback(advice.id, label, note),
    onSuccess: () => {
      onMessage("已记录人工反馈");
      void queryClient.invalidateQueries({ queryKey: ["invest", "advice"] });
    },
    onError: (err) => onMessage(investErrorMessage(err)),
  });

  return (
    <article className="inv-advice-card">
      <div className="inv-advice-card-head">
        <div className="inv-advice-title">
          <span className={`inv-action inv-action-${advice.action.toLowerCase()}`}>{actionLabel(advice.action)}</span>
          <strong>{advice.symbol}</strong>
          <span className="inv-tag">{advice.triggerType === "RULE" ? "规则触发" : advice.triggerType === "DAILY" ? "每日总结" : "手动分析"}</span>
          {advice.promptVersionName && <span className="inv-tag inv-tag-accent">提示词 {advice.promptVersionName}</span>}
          <span className="inv-muted inv-small">{fmtTime(advice.createdAt)} · 触发价 {fmtNum(advice.triggerPrice)}</span>
        </div>
        <div className="inv-advice-meta">
          <span className="inv-tag">置信 {fmtNum(advice.confidence, 2)}</span>
          <span className="inv-tag">模型 {advice.model}</span>
          <span className={`inv-tag ${advice.evalStatus === "EVALUATED" ? "inv-tag-accent" : ""}`}>
            {advice.evalStatus === "EVALUATED" ? "已评估" : "待评估"}
          </span>
        </div>
      </div>
      <p className="inv-advice-summary">{advice.summary}</p>
      {(advice.longTermView || advice.midTermView || advice.shortTermView) && (
        <div className="inv-term-views">
          {advice.longTermView && <div><h4>长期位置</h4><p>{advice.longTermView}</p></div>}
          {advice.midTermView && <div><h4>中期趋势</h4><p>{advice.midTermView}</p></div>}
          {advice.shortTermView && <div><h4>短期波段</h4><p>{advice.shortTermView}</p></div>}
        </div>
      )}
      <div className="inv-two-col inv-advice-detail">
        <div>
          <h4>理由</h4>
          <ul className="inv-bullets">{advice.reasons.map((reason, index) => <li key={index}>{reason}</li>)}</ul>
        </div>
        <div>
          <h4>风险</h4>
          <ul className="inv-bullets inv-risk">{advice.risks.map((risk, index) => <li key={index}>{risk}</li>)}</ul>
        </div>
      </div>
      {advice.evals.length > 0 && (
        <div className="inv-eval-table">
          {advice.evals.map((evalItem) => (
            <div key={evalItem.horizonDays} className={`inv-eval-cell${evalItem.correct ? " correct" : " wrong"}`}>
              <span>T+{evalItem.horizonDays}</span>
              <strong className={toneClass(evalItem.returnPct)}>{fmtPct(evalItem.returnPct)}</strong>
              <small>区间最大涨 {fmtNum(evalItem.maxRunupPct)}% / 跌 {fmtNum(evalItem.maxDrawdownPct)}%</small>
              <em>{evalItem.correct ? "方向正确" : "方向不符"}</em>
            </div>
          ))}
        </div>
      )}
      {(advice.systemPromptSnapshot || advice.userPromptSnapshot || advice.systemPrompt) && (
        <details className="inv-prompt-detail">
          <summary>
            查看本次完整提示词{advice.promptVersionName ? `（${advice.promptVersionName}）` : ""}
          </summary>
          {(advice.systemPromptSnapshot || advice.systemPrompt) && (
            <>
              <h4>System 提示词（实际发送）</h4>
              <pre className="inv-pre">{advice.systemPromptSnapshot || advice.systemPrompt}</pre>
            </>
          )}
          {advice.userPromptSnapshot && (
            <>
              <h4>User 提示词（渲染后实际发送）</h4>
              <pre className="inv-pre">{advice.userPromptSnapshot}</pre>
            </>
          )}
          {!advice.userPromptSnapshot && advice.userTemplate && (
            <>
              <h4>User 模板</h4>
              <pre className="inv-pre">{advice.userTemplate}</pre>
            </>
          )}
          {advice.contextSnapshot && advice.contextSnapshot !== "{}" && (
            <>
              <h4>上下文快照 JSON</h4>
              <pre className="inv-pre">{advice.contextSnapshot}</pre>
            </>
          )}
          {advice.dataQuality && advice.dataQuality !== "{}" && (
            <>
              <h4>数据质量</h4>
              <pre className="inv-pre">{advice.dataQuality}</pre>
            </>
          )}
        </details>
      )}
      <div className="inv-feedback-row">
        <input className="inv-input inv-grow" placeholder="人工复盘备注（可选）" value={note} onChange={(e) => setNote(e.target.value)} />
        <button type="button" className={`inv-btn inv-btn-sm${advice.humanLabel === "CORRECT" ? " inv-btn-primary" : ""}`} onClick={() => feedback.mutate("CORRECT")}>判断正确</button>
        <button type="button" className={`inv-btn inv-btn-sm${advice.humanLabel === "WRONG" ? " inv-btn-primary" : ""}`} onClick={() => feedback.mutate("WRONG")}>判断错误</button>
        <button type="button" className={`inv-btn inv-btn-sm${advice.humanLabel === "WATCHING" ? " inv-btn-primary" : ""}`} onClick={() => feedback.mutate("WATCHING")}>待观察</button>
      </div>
    </article>
  );
}
