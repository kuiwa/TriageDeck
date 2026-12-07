import React, { useCallback, useMemo } from "react";
import type { AlertHistoryView } from "../../../shared/api/types";
import type { AlertsQueryParams } from "../../../features/alerts/hooks/useAlerts";
import { Pagination } from "../../../shared/components/Pagination";
import { SEVERITY_ORDER, severityClass, severityLabel } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { useI18n } from "../../../shared/i18n";

interface HistoryTableProps {
  items: AlertHistoryView[];
  total: number;
  page: number;
  size: number;
  onPageChange: (page: number) => void;
  /** 当前生效的过滤条件（用于与内部状态同步，切换标签时不丢失） */
  filter?: AlertsQueryParams;
  /** 过滤条件变化时回调；不传则不显示过滤栏 */
  onFilterChange?: (next: Partial<AlertsQueryParams>) => void;
}

export function HistoryTable({
  items,
  total,
  page,
  size,
  onPageChange,
  filter,
  onFilterChange,
}: HistoryTableProps) {
  const { t } = useI18n();
  // 受控组件：过滤值直接从父组件传入的 filter 读取，组件内部不再另存一份状态。
  const filterSeverity = filter?.severity ?? "";
  const filterSource = filter?.source ?? "";
  const filterClearedBy = filter?.clearedBy ?? "";
  const filterKeyword = filter?.keyword ?? "";
  const filterFrom = filter?.from ?? "";
  const filterTo = filter?.to ?? "";

  const hasActiveFilter = useMemo(
    () =>
      Boolean(
        filter?.severity ||
          filter?.source ||
          filter?.clearedBy ||
          filter?.keyword ||
          filter?.from ||
          filter?.to,
      ),
    [filter],
  );

  const handleSeverityChange = useCallback(
    (e: React.ChangeEvent<HTMLSelectElement>) => {
      const v = e.target.value;
      onFilterChange?.({ severity: v || undefined });
    },
    [onFilterChange],
  );
  const handleSourceChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      onFilterChange?.({ source: v || undefined });
    },
    [onFilterChange],
  );
  const handleClearedByChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      onFilterChange?.({ keyword: undefined, clearedBy: v || undefined });
    },
    [onFilterChange],
  );
  const handleKeywordChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      onFilterChange?.({ keyword: v || undefined, clearedBy: undefined });
    },
    [onFilterChange],
  );
  const handleFromChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value || undefined;
      onFilterChange?.({ from: v });
    },
    [onFilterChange],
  );
  const handleToChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value || undefined;
      onFilterChange?.({ to: v });
    },
    [onFilterChange],
  );
  const handleReset = useCallback(() => {
    onFilterChange?.({
      severity: undefined,
      source: undefined,
      clearedBy: undefined,
      keyword: undefined,
      from: undefined,
      to: undefined,
    });
  }, [onFilterChange]);

  return (
    <section className="alert-card" aria-labelledby="history-title">
      <div className="alert-card-header">
        <div>
          <h2 className="section-title" id="history-title">{t("alerts.history.title")}</h2>
          <p className="section-caption">
            {t("alerts.active.summary", { total, page: page + 1, size })}
          </p>
        </div>
      </div>

      {onFilterChange && (
        <div className="audit-filter">
          <div className="filter-row">
            <span className="filter-label">{t("alerts.filter.severity")}</span>
            <select
              className="filter-input"
              value={filterSeverity ?? ""}
              onChange={handleSeverityChange}
            >
              <option value="">{t("common.value.all")}</option>
              {SEVERITY_ORDER.map((s) => (
                <option key={s} value={s}>
                  {severityLabel(t, s)} ({s})
                </option>
              ))}
            </select>
            <span className="filter-label">{t("alerts.filter.source")}</span>
            <input
              className="filter-input"
              type="text"
              value={filterSource ?? ""}
              onChange={handleSourceChange}
              placeholder={t("alerts.filter.sourcePlaceholder")}
            />
            <span className="filter-label">{t("alerts.filter.clearedBy")}</span>
            <input
              className="filter-input"
              type="text"
              value={filterClearedBy ?? ""}
              onChange={handleClearedByChange}
              placeholder={t("alerts.filter.clearedByPlaceholder")}
            />
            <span className="filter-label">{t("alerts.filter.keyword")}</span>
            <input
              className="filter-input"
              type="text"
              value={filterKeyword ?? ""}
              onChange={handleKeywordChange}
              placeholder={t("alerts.filter.keywordPlaceholder")}
            />
            <span className="filter-label">{t("alerts.filter.from")}</span>
            <input
              className="filter-input"
              type="datetime-local"
              value={filterFrom ?? ""}
              onChange={handleFromChange}
            />
            <span className="filter-label">{t("alerts.filter.to")}</span>
            <input
              className="filter-input"
              type="datetime-local"
              value={filterTo ?? ""}
              onChange={handleToChange}
            />
            {hasActiveFilter && (
              <button
                type="button"
                className="button button-quiet button-small"
                onClick={handleReset}
              >
                {t("alerts.filter.reset")}
              </button>
            )}
          </div>
        </div>
      )}

      <div className="table-scroll" tabIndex={0} aria-label={t("alerts.history.scrollAria")}>
        <table className="alert-table">
          <caption className="sr-only">{t("alerts.history.caption")}</caption>
          <thead>
            <tr>
              <th scope="col">{t("alerts.column.id")}</th>
              <th scope="col">{t("alerts.column.severity")}</th>
              <th scope="col">{t("alerts.column.source")}</th>
              <th scope="col">{t("alerts.column.type")}</th>
              <th scope="col">{t("alerts.column.resource")}</th>
              <th scope="col">{t("alerts.column.message")}</th>
              <th scope="col">{t("alerts.column.lastSeen")}</th>
              <th scope="col">{t("alerts.column.occurrenceCount")}</th>
              <th scope="col">{t("alerts.column.clearedAt")}</th>
              <th scope="col">{t("alerts.column.clearedBy")}</th>
            </tr>
          </thead>
          <tbody>
            {items.length === 0 ? (
              <tr>
                <td colSpan={10} className="empty-state">
                  {t("alerts.history.empty")}
                </td>
              </tr>
            ) : (
              items.map((alert) => (
                <tr key={alert.fingerprint}>
                  <td className="cell-mono cell-id">{alert.id}</td>
                  <td>
                    <span className={`severity-badge ${severityClass(alert.severity)}`}>
                      {alert.severity}
                    </span>
                  </td>
                  <td className="cell-mono">{alert.source}</td>
                  <td className="cell-mono">{alert.type}</td>
                  <td className="cell-mono">{alert.resourceId}</td>
                  <td className="cell-message">{alert.message}</td>
                  <td className="cell-mono">{formatLocalDateTime(alert.lastSeenAt)}</td>
                  <td className="cell-mono">{alert.occurrenceCount}</td>
                  <td className="cell-mono">{formatLocalDateTime(alert.clearedAt)}</td>
                  <td className="cell-mono">{alert.clearedBy}</td>
                </tr>
              ))
            )}
          </tbody>
        </table>
      </div>
      <div className="pagination-bar">
        <Pagination
          page={page}
          size={size}
          total={total}
          onPageChange={onPageChange}
          ariaLabel={t("alerts.history.paginationAria")}
        />
      </div>
    </section>
  );
}