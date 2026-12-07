import React, { useState } from "react";
import { useAiQuery } from "../hooks/useAiQuery";
import { severityClass } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { useI18n, type MessageKey, type Translate } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

interface AiQueryPanelProps {
  accessToken: string | null;
}

// 只放告警域示例：AI 查询只读告警(alerts_active)，不含登录/审计事件，
// 因此不要给出“登录失败/登出/越权”这类审计域提示（必然为空）。
const EXAMPLES: MessageKey[] = [
  "ai.example.payment",
  "ai.example.highSeverity",
  "ai.example.database",
];

/** 时间入参显示为「本地时间（UTC 原值）」，便于对照提示词里模型产出的 UTC。 */
function describeRangeUtcLocal(
  iso: string | null | undefined,
  t: Translate,
): string {
  if (!iso) return "—";
  const local = formatLocalDateTime(iso);
  return local === "—" || local === iso
    ? iso
    : t("ai.range.localUtc", { local, utc: iso });
}

export function AiQueryPanel({ accessToken }: AiQueryPanelProps) {
  const { t } = useI18n();
  const [question, setQuestion] = useState("");
  const mutation = useAiQuery(accessToken);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = question.trim();
    if (!trimmed) return;
    mutation.mutate({ question: trimmed, limit: 20 });
  };

  const fillExample = (key: MessageKey) => {
    setQuestion(t(key));
  };

  return (
    <section className="ai-card" aria-labelledby="ai-query-title">
      <div className="ai-card-header">
        <div>
          <h2 className="section-title" id="ai-query-title">
            {t("ai.title")}
          </h2>
          <p className="section-caption">
            {t("ai.caption")}
          </p>
        </div>
      </div>

      <form className="ai-form" onSubmit={handleSubmit}>
        <input
          className="ai-input"
          type="text"
          value={question}
          onChange={(e) => setQuestion(e.target.value)}
          placeholder={t("ai.placeholder")}
          maxLength={500}
          aria-label={t("ai.inputAria")}
        />
        <button
          type="submit"
          className="button button-primary"
          disabled={mutation.isPending || !accessToken || !question.trim()}
        >
          {mutation.isPending ? t("ai.querying") : t("ai.submit")}
        </button>
      </form>

      <div className="ai-examples">
        <span className="filter-label">{t("ai.examples")}</span>
        {EXAMPLES.map((ex) => (
          <button
            key={ex}
            type="button"
            className="filter-chip"
            onClick={() => fillExample(ex)}
          >
            {t(ex)}
          </button>
        ))}
      </div>

      {mutation.isError && (
        <div className="error-toast" role="alert">
          {describeApiError(mutation.error, t, "errors.aiQuery")}
        </div>
      )}

      {mutation.data && (
        <div className="ai-result">
          {mutation.data.explanation && (
            <div className="ai-hint">{mutation.data.explanation}</div>
          )}
          {mutation.data.droppedFields.length > 0 && (
            <div className="ai-hint ai-hint-warn">
              {t("ai.droppedFields", {
                fields: mutation.data.droppedFields.join(t("ai.result.listSeparator")),
              })}
            </div>
          )}

          <div className="ai-filter-panel" aria-label={t("ai.filterPanelAria")}>
            <div className="ai-filter-panel-head">
              <h3 className="detail-section-title">{t("ai.filterTitle")}</h3>
              <span className="section-caption">
                {t("ai.question", { question: mutation.variables?.question ?? "—" })}
              </span>
            </div>
            <div className="detail-grid">
              <div className="detail-field">
                <dt>{t("ai.filter.scope")}</dt>
                <dd>
                  {mutation.data.filter.scope === "active"
                    ? t("ai.filter.scope.active")
                    : mutation.data.filter.scope === "history"
                      ? t("ai.filter.scope.history")
                      : mutation.data.filter.scope ?? "—"}
                </dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.severities")}</dt>
                <dd>
                  {mutation.data.filter.severities.length > 0
                    ? mutation.data.filter.severities.join(t("ai.result.listSeparator"))
                    : t("ai.filter.all")}
                </dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.sources")}</dt>
                <dd>
                  {mutation.data.filter.sources.length > 0
                    ? mutation.data.filter.sources.join(t("ai.result.listSeparator"))
                    : t("ai.filter.all")}
                </dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.keyword")}</dt>
                <dd>{mutation.data.filter.keyword ?? t("ai.filter.unlimited")}</dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.clearedBy")}</dt>
                <dd>{mutation.data.filter.clearedBy ?? t("ai.filter.unlimited")}</dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.from")}</dt>
                <dd className="cell-mono">{describeRangeUtcLocal(mutation.data.filter.from, t)}</dd>
              </div>
              <div className="detail-field">
                <dt>{t("ai.filter.to")}</dt>
                <dd className="cell-mono">{describeRangeUtcLocal(mutation.data.filter.to, t)}</dd>
              </div>
            </div>
            <details className="ai-filter-json-details" open>
              <summary>{t("ai.filter.jsonSummary")}</summary>
              <pre className="ai-filter-json">{JSON.stringify(mutation.data.filter, null, 2)}</pre>
            </details>
            <p className="section-caption">
              {t("ai.filter.note")}
            </p>
          </div>

          <p className="section-caption">
            {t("ai.result.summary", {
              total: mutation.data.total,
              shown: mutation.data.items.length,
            })}
          </p>

          <div className="table-scroll" tabIndex={0} aria-label={t("ai.result.scrollAria")}>
            <table className="alert-table">
              <caption className="sr-only">{t("ai.result.caption")}</caption>
              <thead>
                <tr>
                  <th scope="col">{t("ai.column.id")}</th>
                  <th scope="col">{t("ai.column.severity")}</th>
                  <th scope="col">{t("ai.column.source")}</th>
                  <th scope="col">{t("ai.column.type")}</th>
                  <th scope="col">{t("ai.column.resource")}</th>
                  <th scope="col">{t("ai.column.message")}</th>
                  <th scope="col">{t("ai.column.lastSeen")}</th>
                  <th scope="col">{t("ai.column.occurrenceCount")}</th>
                </tr>
              </thead>
              <tbody>
                {mutation.data.items.length === 0 ? (
                  <tr>
                    <td colSpan={8} className="empty-state">
                      {t("ai.result.empty")}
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