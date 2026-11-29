import React, { useState } from "react";
import { useAiQuery } from "../hooks/useAiQuery";
import { severityClass } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";

interface AiQueryPanelProps {
  accessToken: string | null;
}

// 只放告警域示例：AI 查询只读告警(alerts_active)，不含登录/审计事件，
// 因此不要给出“登录失败/登出/越权”这类审计域提示（必然为空）。
const EXAMPLES = [
  "昨天下午有没有支付相关的严重告警",
  "最近7天的高级别告警",
  "数据库超时相关的告警",
];

/** 时间入参显示为「本地时间（UTC 原值）」，便于对照提示词里模型产出的 UTC。 */
function describeRangeUtcLocal(iso: string | null | undefined): string {
  if (!iso) return "—";
  const local = formatLocalDateTime(iso);
  return local === "—" || local === iso ? iso : `${local}（UTC ${iso}）`;
}

export function AiQueryPanel({ accessToken }: AiQueryPanelProps) {
  const [question, setQuestion] = useState("");
  const mutation = useAiQuery(accessToken);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = question.trim();
    if (!trimmed) return;
    mutation.mutate({ question: trimmed, limit: 20 });
  };

  const fillExample = (text: string) => {
    setQuestion(text);
  };

  return (
    <section className="ai-card" aria-labelledby="ai-query-title">
      <div className="ai-card-header">
        <div>
          <h2 className="section-title" id="ai-query-title">
            AI 自然语言查询
          </h2>
          <p className="section-caption">
            用一句话描述要查的告警，AI 会转换为受控筛选条件（只读，不会修改任何数据）。
            仅查询当前活动告警，不包含登录/登出/越权等审计记录（审计请用「审计时间线」页）。
          </p>
        </div>
      </div>

      <form className="ai-form" onSubmit={handleSubmit}>
        <input
          className="ai-input"
          type="text"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder="例如：昨天下午有没有支付相关的严重告警"
          maxLength={500}
          aria-label="自然语言查询问题"
        />
        <button
          type="submit"
          className="button button-primary"
          disabled={mutation.isPending || !accessToken || !question.trim()}
        >
          {mutation.isPending ? "查询中…" : "查询"}
        </button>
      </form>

      <div className="ai-examples">
        <span className="filter-label">示例：</span>
        {EXAMPLES.map((ex) => (
          <button
            key={ex}
            type="button"
            className="filter-chip"
            onClick={() => fillExample(ex)}
          >
            {ex}
          </button>
        ))}
      </div>

      {mutation.isError && (
        <div className="error-toast" role="alert">
          {mutation.error.message}
        </div>
      )}

      {mutation.data && (
        <div className="ai-result">
          {mutation.data.explanation && (
            <div className="ai-hint">{mutation.data.explanation}</div>
          )}
          {mutation.data.droppedFields.length > 0 && (
            <div className="ai-hint ai-hint-warn">
              已忽略无法映射的字段：{mutation.data.droppedFields.join("、")}
            </div>
          )}

          <div className="ai-filter-panel" aria-label="本次实际使用的过滤条件">
            <div className="ai-filter-panel-head">
              <h3 className="detail-section-title">本次实际过滤条件</h3>
              <span className="section-caption">
                问题：<span className="cell-mono">{mutation.variables?.question ?? "—"}</span>
              </span>
            </div>
            <div className="detail-grid">
              <div className="detail-field">
                <dt>范围 scope</dt>
                <dd>{mutation.data.filter.scope ?? "—"}</dd>
              </div>
              <div className="detail-field">
                <dt>级别 severities</dt>
                <dd>
                  {mutation.data.filter.severities.length > 0
                    ? mutation.data.filter.severities.join("、")
                    : "全部（不限）"}
                </dd>
              </div>
              <div className="detail-field">
                <dt>来源 sources</dt>
                <dd>
                  {mutation.data.filter.sources.length > 0
                    ? mutation.data.filter.sources.join("、")
                    : "全部（不限）"}
                </dd>
              </div>
              <div className="detail-field">
                <dt>关键词 keyword</dt>
                <dd>{mutation.data.filter.keyword ?? "不限"}</dd>
              </div>
              <div className="detail-field">
                <dt>处理人 clearedBy</dt>
                <dd>{mutation.data.filter.clearedBy ?? "不限"}</dd>
              </div>
              <div className="detail-field">
                <dt>起 from（本地 / UTC）</dt>
                <dd className="cell-mono">{describeRangeUtcLocal(mutation.data.filter.from)}</dd>
              </div>
              <div className="detail-field">
                <dt>止 to（本地 / UTC）</dt>
                <dd className="cell-mono">{describeRangeUtcLocal(mutation.data.filter.to)}</dd>
              </div>
            </div>
            <details className="ai-filter-json-details" open>
              <summary>filter JSON（对照 / 复制用于调提示词）</summary>
              <pre className="ai-filter-json">{JSON.stringify(mutation.data.filter, null, 2)}</pre>
            </details>
            <p className="section-caption">
              说明：级别/来源为空数组、关键词/处理人为空，表示该维度不限制（查询全部）。
            </p>
          </div>

          <p className="section-caption">
            共 {mutation.data.total} 条匹配，展示前 {mutation.data.items.length} 条。
          </p>

          <div className="table-scroll" tabIndex={0} aria-label="AI 查询结果列表">
            <table className="alert-table">
              <caption className="sr-only">AI 查询结果</caption>
              <thead>
                <tr>
                  <th scope="col">告警 ID</th>
                  <th scope="col">级别</th>
                  <th scope="col">来源</th>
                  <th scope="col">类型</th>
                  <th scope="col">资源</th>
                  <th scope="col">告警内容</th>
                  <th scope="col">最近发生</th>
                  <th scope="col">发生次数</th>
                </tr>
              </thead>
              <tbody>
                {mutation.data.items.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="empty-state">
                      没有匹配的告警。
                    </td>
                  </tr>
                ) : (
                  mutation.data.items.map((item) => (
                    <tr key={item.fingerprint}>
                      <td className="cell-mono cell-id">{item.id}</td>
                      <td>
                        <span className={`severity-badge ${severityClass(item.severity)}`}>
                          {item.severity}
                        </span>
                      </td>
                      <td className="cell-mono">{item.source}</td>
                      <td className="cell-mono">{item.type}</td>
                      <td className="cell-mono">{item.resourceId}</td>
                      <td className="cell-message">{item.message}</td>
                      <td className="cell-mono">{formatLocalDateTime(item.lastSeenAt)}</td>
                      <td className="cell-mono">{item.occurrenceCount}</td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </section>
  );
}