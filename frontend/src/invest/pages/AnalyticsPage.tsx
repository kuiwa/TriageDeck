import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { investApi, investErrorMessage } from "../api";
import { actionLabel, fmtNum, fmtPct, toneClass } from "../util";

const GROUPS = [
  { key: "action", label: "按动作" },
  { key: "promptVersion", label: "按提示词版本" },
  { key: "rule", label: "按规则" },
  { key: "model", label: "按模型" },
];

export function AnalyticsPage() {
  const [groupBy, setGroupBy] = useState("action");
  const analytics = useQuery({
    queryKey: ["invest", "analytics", groupBy],
    queryFn: () => investApi.analytics(groupBy),
    refetchInterval: 60000,
  });
  const data = analytics.data;

  return (
    <div className="inv-page">
      <section className="inv-card">
        <div className="inv-card-head">
          <div>
            <h2>LLM 决策效果统计</h2>
            <p className="inv-muted inv-small">按 T+5 交易日评估结果统计；样本量小时仅供参考，不构成投资建议</p>
          </div>
          <div className="inv-segment inv-segment-sm">
            {GROUPS.map((group) => (
              <button key={group.key} type="button" className={groupBy === group.key ? "active" : ""}
                onClick={() => setGroupBy(group.key)}>{group.label}</button>
            ))}
          </div>
        </div>
        {analytics.isError && <p className="inv-error">{investErrorMessage(analytics.error)}</p>}
        <div className="inv-kpi-grid inv-kpi-grid-3">
          <div className="inv-kpi-card inv-kpi-primary">
            <span className="inv-kpi-label">评估样本</span>
            <strong className="inv-kpi-value">{data?.totalSamples ?? 0}</strong>
            <span className="inv-kpi-sub">T+{data?.horizonDays ?? 5} 交易日</span>
          </div>
          <div className="inv-kpi-card">
            <span className="inv-kpi-label">总体胜率</span>
            <strong className="inv-kpi-value">{fmtNum(data?.overallWinRatePct ?? 0, 1)}%</strong>
            <span className="inv-kpi-sub">方向判定正确占比</span>
          </div>
          <div className="inv-kpi-card">
            <span className="inv-kpi-label">平均收益</span>
            <strong className={`inv-kpi-value ${toneClass(data?.overallAvgReturnPct ?? 0)}`}>{fmtPct(data?.overallAvgReturnPct ?? 0)}</strong>
            <span className="inv-kpi-sub">全部已评估建议均值</span>
          </div>
        </div>
      </section>

      <section className="inv-card">
        <h3>分组表现</h3>
        <div className="inv-analytics-list">
          {(data?.groups ?? []).map((group) => {
            const label = group.key === "BUY" || group.key === "SELL" || group.key === "HOLD" || group.key === "WATCH" || group.key === "AVOID"
              ? actionLabel(group.key) : group.key;
            const width = Math.min(100, Math.max(0, group.winRatePct));
            return (
              <div key={group.key} className="inv-analytics-row">
                <div className="inv-analytics-label">
                  <strong>{label}</strong>
                  <span className="inv-muted inv-small">{group.sampleCount} 样本 · {group.correctCount} 正确</span>
                </div>
                <div className="inv-analytics-bar"><i style={{ width: `${width}%` }} /></div>
                <div className="inv-analytics-numbers">
                  <strong>{fmtNum(group.winRatePct, 1)}%</strong>
                  <span className={toneClass(group.avgReturnPct)}>{fmtPct(group.avgReturnPct)}</span>
                  <small className="inv-muted">回撤 {fmtNum(group.avgMaxDrawdownPct)}%</small>
                </div>
              </div>
            );
          })}
          {(data?.groups ?? []).length === 0 && (
            <div className="inv-empty">暂无已评估样本。建议触发后需要等待 T+5 交易日行情回补完成评估。</div>
          )}
        </div>
      </section>
    </div>
  );
}
