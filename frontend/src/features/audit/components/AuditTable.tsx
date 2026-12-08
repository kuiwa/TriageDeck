import React, { useCallback, useMemo, useState } from "react";
import type {
  AuditAction,
  AuditEventView,
  AuditQueryParams,
  Outcome,
} from "../../../shared/api/types";
import { useAuditEvents } from "../hooks/useAuditEvents";
import { Pagination } from "../../../shared/components/Pagination";
import { exportAuditEvents } from "../../../shared/api/apiClient";
import { ApiRequestError } from "../../../shared/api/apiError";
import { useI18n, type MessageKey } from "../../../shared/i18n";
import { matchesKeyword, rowSearchText } from "../../../shared/table/filterRows";
import { describeApiError } from "../../../shared/i18n/errors";

const PAGE_SIZE = 20;

const ACTION_MESSAGE_KEYS: Record<AuditAction, MessageKey> = {
  LOGIN: "audit.action.LOGIN",
  LOGOUT: "audit.action.LOGOUT",
  LOGIN_FAILED: "audit.action.LOGIN_FAILED",
  ALERT_CLEARED: "audit.action.ALERT_CLEARED",
  ACCESS_DENIED: "audit.action.ACCESS_DENIED",
};

const OUTCOME_MESSAGE_KEYS: Record<Outcome, MessageKey> = {
  SUCCESS: "audit.outcome.SUCCESS",
  DENIED: "audit.outcome.DENIED",
  FAILED: "audit.outcome.FAILED",
};

const ALL_ACTIONS: AuditAction[] = [
  "LOGIN",
  "LOGOUT",
  "LOGIN_FAILED",
  "ALERT_CLEARED",
  "ACCESS_DENIED",
];

const ALL_OUTCOMES: Outcome[] = ["SUCCESS", "DENIED", "FAILED"];

interface AuditTableProps {
  accessToken: string | null;
}

export function AuditTable({ accessToken }: AuditTableProps) {
  const { t } = useI18n();
  const [params, setParams] = useState<AuditQueryParams>({
    from: defaultFrom(),
    size: PAGE_SIZE,
  });
  const [page, setPage] = useState(0);
  // 用户关键字只在前端过滤已加载结果，不发送到后端（需求 10）。
  const [actorKeyword, setActorKeyword] = useState("");

  const query = useAuditEvents(
    accessToken,
    { ...params, page },
    Boolean(accessToken)
  );

  const data = query.data;
  const items: AuditEventView[] = data?.items ?? [];
  const total = data?.total ?? 0;

  const [exporting, setExporting] = useState(false);
  const [exportError, setExportError] = useState<unknown>(null);

  const handleExport = useCallback(async () => {
    if (!accessToken) return;
    setExporting(true);
    setExportError(null);
    try {
      // 导出不带分页参数，服务端返回全部匹配行（受 50000 行上限保护）
      const { page, size, ...exportParams } = params;
      await exportAuditEvents(accessToken, exportParams);
    } catch (error) {
      setExportError(error);
    } finally {
      setExporting(false);
    }
  }, [accessToken, params]);

  const handleFromChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      setParams((p) => ({ ...p, from: e.target.value, page: 0 }));
    },
    []
  );
  const handleToChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      setParams((p) => ({ ...p, to: e.target.value || undefined, page: 0 }));
    },
    []
  );
  const handleActorChange = useCallback((e: React.ChangeEvent<HTMLInputElement>) => {
    setActorKeyword(e.target.value);
  }, []);
  const handleActionToggle = useCallback(
    (action: AuditAction) => {
      setParams((p) => {
        const current = p.action ?? [];
        const next = current.includes(action)
          ? current.filter((a) => a !== action)
          : [...current, action];
        return { ...p, action: next, page: 0 };
      });
    },
    []
  );
  const handleOutcomeToggle = useCallback(
    (outcome: Outcome) => {
      setParams((p) => {
        const current = p.outcome ?? [];
        const next = current.includes(outcome)
          ? current.filter((o) => o !== outcome)
          : [...current, outcome];
        return { ...p, outcome: next, page: 0 };
      });
    },
    []
  );
  const handlePageChange = useCallback((nextPage: number) => {
    setPage(nextPage);
    setParams((p) => ({ ...p, page: nextPage }));
  }, []);

  const applyRange = useCallback((days: number) => {
    const now = new Date();
    const from = new Date(now.getTime() - days * 24 * 60 * 60 * 1000);
    setParams((p) => ({
      ...p,
      from: toLocalInput(from),
      to: toLocalInput(now),
      page: 0,
    }));
    setPage(0);
  }, []);

  const handleReset = useCallback(() => {
    setParams({ from: defaultFrom(), size: PAGE_SIZE, page: 0 });
    setPage(0);
  }, []);

  const visibleItems = useMemo(
    () =>
      actorKeyword.trim() === ""
        ? items
        : items.filter((event) =>
            matchesKeyword(rowSearchText(event), actorKeyword),
          ),
    [items, actorKeyword],
  );

  const activeFilterSummary = useMemo(() => {
    const parts: string[] = [];
    if (actorKeyword.trim()) parts.push(t("audit.activeFilter.actor", { value: actorKeyword.trim() }));
    if (params.action?.length) {
      parts.push(t("audit.activeFilter.action", {
        value: params.action.map((a) => t(ACTION_MESSAGE_KEYS[a])).join("/"),
      }));
    }
    if (params.outcome?.length) {
      parts.push(t("audit.activeFilter.outcome", {
        value: params.outcome.map((o) => t(OUTCOME_MESSAGE_KEYS[o])).join("/"),
      }));
    }
    return parts;
  }, [actorKeyword, params.action, params.outcome, t]);

  const isActionSelected = useMemo(
    () => (action: AuditAction) => (params.action ?? []).includes(action),
    [params.action]
  );
  const isOutcomeSelected = useMemo(
    () => (outcome: Outcome) => (params.outcome ?? []).includes(outcome),
    [params.outcome]
  );
  return (
    <section className="audit-card" aria-labelledby="audit-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="audit-title">
            {t("audit.title")}
          </h2>
          <p className="section-caption">
            {t("audit.caption")}
          </p>
        </div>
      </div>

      <div className="audit-filter">
        <div className="audit-intro">
          <p>
            {t("audit.intro")}
          </p>
          <p className="audit-intro-sub">
            {t("audit.introSub")}
          </p>
        </div>

        <div className="filter-row">
          <span className="filter-label">{t("audit.quickTime")}</span>
          <div className="filter-chips">
            <button type="button" className="filter-chip" onClick={() => applyRange(0)}>
              {t("audit.today")}
            </button>
            <button type="button" className="filter-chip" onClick={() => applyRange(7)}>
              {t("audit.last7")}
            </button>
            <button type="button" className="filter-chip" onClick={() => applyRange(30)}>
              {t("audit.last30")}
            </button>
            <button type="button" className="filter-chip" onClick={() => applyRange(90)}>
              {t("audit.last90")}
            </button>
          </div>
          <button
            type="button"
            className="button button-quiet button-small"
            onClick={handleReset}
          >
            {t("audit.reset")}
          </button>
        </div>

        <div className="filter-row">
          <span className="filter-label">{t("audit.from")}</span>
          <input
            className="filter-input"
            type="datetime-local"
            value={params.from}
            onChange={handleFromChange}
            required
          />
          <span className="filter-label">{t("audit.to")}</span>
          <input
            className="filter-input"
            type="datetime-local"
            value={params.to || ""}
            onChange={handleToChange}
          />
          <span className="filter-label">{t("audit.actor")}</span>
          <input
            className="filter-input"
            type="text"
            value={actorKeyword}
            onChange={handleActorChange}
            placeholder={t("audit.actorPlaceholder")}
          />
        </div>

        <div className="filter-row">
          <span className="filter-label">{t("audit.action")}</span>
          <div className="filter-chips" role="group" aria-label={t("audit.actionFilterAria")}>
            {ALL_ACTIONS.map((action) => {
              const selected = isActionSelected(action);
              return (
                <button
                  key={action}
                  type="button"
                  aria-pressed={selected}
                  className={`filter-chip ${selected ? "filter-chip-active" : ""}`}
                  onClick={() => handleActionToggle(action)}
                >
                  {selected ? "✓ " : ""}
                  {t(ACTION_MESSAGE_KEYS[action])}
                </button>
              );
            })}
          </div>
        </div>

        <div className="filter-row">
          <span className="filter-label">{t("audit.outcome")}</span>
          <div className="filter-chips" role="group" aria-label={t("audit.outcomeFilterAria")}>
            {ALL_OUTCOMES.map((outcome) => {
              const selected = isOutcomeSelected(outcome);
              return (
                <button
                  key={outcome}
                  type="button"
                  aria-pressed={selected}
                  className={`filter-chip ${selected ? "filter-chip-active" : ""}`}
                  onClick={() => handleOutcomeToggle(outcome)}
                >
                  {selected ? "✓ " : ""}
                  {t(OUTCOME_MESSAGE_KEYS[outcome])}
                </button>
              );
            })}
          </div>
        </div>

        {activeFilterSummary.length > 0 && (
          <p className="audit-active-filters">
            {t("audit.activeFilters", { filters: activeFilterSummary.join(t("audit.activeFiltersSeparator")) })}
          </p>
        )}
      </div>

      {/* 导出操作区 */}
      <div className="audit-export">
        <button
          type="button"
          className="button button-secondary"
          onClick={handleExport}
          disabled={exporting || items.length === 0}
        >
          {exporting ? t("audit.exporting") : t("audit.export")}
        </button>
        {exportError !== null && (
          <div className="error-toast" role="alert">
            {exportError instanceof ApiRequestError && exportError.code === "EXPORT_TOO_LARGE"
              ? t("audit.exportTooLarge", { limit: 50000 })
              : describeApiError(exportError, t, "errors.auditExport")}
          </div>
        )}
      </div>

      {query.isError && (
        <div className="error-toast" role="alert">
          {t("audit.queryFailed", { message: describeApiError(query.error, t, "errors.auditQuery") })}
        </div>
      )}

      {data && (
        <div className="audit-summary">
          {t("audit.summary", {
            total,
            filters: activeFilterSummary.length > 0 ? t("audit.summary.filtered") : "",
          })}
          {actorKeyword.trim() !== "" && (
            <span className="audit-summary-hint"> {t("audit.actorClientHint", { matched: visibleItems.length })}</span>
          )}
          {total === 0 && !data.eventsCollected && !data.eventsDisabled && (
            <span className="audit-summary-hint">
              {t("audit.summary.collectorHint")}
            </span>
          )}
        </div>
      )}

      {data && total === 0 && (
        <div className="audit-empty-hint">
          <strong>{t("audit.emptyTitle")}</strong>
          <ul>
            <li>{t("audit.emptyHint1")}</li>
            <li>{t("audit.emptyHint2")}</li>
            <li>{t("audit.emptyHint3")}</li>
            <li>{t("audit.emptyHint4")}</li>
          </ul>
        </div>
      )}

      <div className="table-scroll" tabIndex={0} aria-label={t("audit.scrollAria")}>
        <table className="alert-table">
          <caption className="sr-only">{t("audit.captionSr")}</caption>
          <thead>
            <tr>
              <th scope="col">{t("audit.column.occurredAt")}</th>
              <th scope="col">{t("audit.column.actor")}</th>
              <th scope="col">{t("audit.column.actorType")}</th>
              <th scope="col">{t("audit.column.action")}</th>
              <th scope="col">{t("audit.column.targetType")}</th>
              <th scope="col">{t("audit.column.target")}</th>
              <th scope="col">{t("audit.column.outcome")}</th>
              <th scope="col">{t("audit.column.source")}</th>
              <th scope="col">{t("audit.column.clientNet")}</th>
              <th scope="col">{t("audit.column.detail")}</th>
            </tr>
          </thead>
          <tbody>
            {visibleItems.length === 0 ? (
              <tr>
                <td colSpan={10} className="empty-state">
                  {t("audit.empty")}
                </td>
              </tr>
            ) : (
              visibleItems.map((event) => (
                <tr key={event.id}>
                  <td className="cell-mono">{event.occurredAt}</td>
                  <td className="cell-mono">{event.actor}</td>
                  <td className="cell-mono">{event.actorType}</td>
                  <td className="cell-mono">{t(ACTION_MESSAGE_KEYS[event.action])}</td>
                  <td className="cell-mono">{event.targetType}</td>
                  <td className="cell-mono">{event.targetId ?? "—"}</td>
                  <td className={`cell-outcome ${event.outcome === "DENIED" ? "outcome-denied" : ""}`}>
                    {t(OUTCOME_MESSAGE_KEYS[event.outcome])}
                  </td>
                  <td className="cell-mono">{event.source}</td>
                  <td className="cell-mono">{event.clientNet ?? "—"}</td>
                  <td className="cell-message">{formatDetail(event.detail)}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
      <div className="pagination-bar">
        <Pagination
          page={page}
          size={data?.size ?? PAGE_SIZE}
          total={total}
          onPageChange={handlePageChange}
          ariaLabel={t("audit.paginationAria")}
        />
      </div>
    </section>
  );
}

function defaultFrom(): string {
  const d = new Date();
  d.setDate(d.getDate() - 7);
  return toLocalInput(d);
}

function toLocalInput(date: Date): string {
  const d = new Date(date.getTime());
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 16);
}

function formatDetail(detail: Record<string, unknown>): string {
  if (!detail || Object.keys(detail).length === 0) return "—";
  return Object.entries(detail)
    .map(([k, v]) => `${k}=${String(v)}`)
    .join("; ");
}