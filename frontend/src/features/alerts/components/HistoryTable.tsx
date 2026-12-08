import { useEffect, useMemo } from "react";
import type { AlertHistoryView } from "../../../shared/api/types";
import type { AlertsQueryParams } from "../../../features/alerts/hooks/useAlerts";
import { Pagination } from "../../../shared/components/Pagination";
import { SortableHeader } from "../../../shared/components/SortableHeader";
import { SEVERITY_ORDER, severityClass } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { matchesKeyword, rowSearchText, withinRange } from "../../../shared/table/filterRows";
import { ariaSort, useSortedRows, useTableSort, type SortValue } from "../../../shared/table/useTableSort";
import { useI18n } from "../../../shared/i18n";
import { AlertFilterBar } from "./AlertFilterBar";

type HistorySortKey =
  | "id"
  | "severity"
  | "source"
  | "type"
  | "resourceId"
  | "message"
  | "lastSeenAt"
  | "occurrenceCount"
  | "clearedAt"
  | "clearedBy";

interface HistoryTableProps {
  /** 全量历史数据集，过滤/排序/分页在组件内完成。 */
  items: AlertHistoryView[];
  truncated?: boolean;
  page: number;
  size: number;
  onPageChange: (page: number) => void;
  /** 点击行进入详情页（历史记录复用同一个详情端点）。 */
  onRowClick?: (alertId: string) => void;
  filter: AlertsQueryParams;
  onFilterChange: (next: Partial<AlertsQueryParams>) => void;
}

export function HistoryTable({
  items,
  truncated = false,
  page,
  size,
  onPageChange,
  onRowClick,
  filter,
  onFilterChange,
}: HistoryTableProps) {
  const { t } = useI18n();

  // 历史默认按清除时间倒序（最近清除的在前）。
  const { sort, toggle } = useTableSort<HistorySortKey>("clearedAt", "desc");

  const accessors = useMemo<Record<HistorySortKey, (alert: AlertHistoryView) => SortValue>>(
    () => ({
      id: (a) => a.id,
      severity: (a) => SEVERITY_ORDER.indexOf(a.severity as (typeof SEVERITY_ORDER)[number]),
      source: (a) => a.source,
      type: (a) => a.type,
      resourceId: (a) => a.resourceId,
      message: (a) => a.message,
      lastSeenAt: (a) => a.lastSeenAt,
      occurrenceCount: (a) => a.occurrenceCount,
      clearedAt: (a) => a.clearedAt,
      clearedBy: (a) => a.clearedBy,
    }),
    [],
  );

  // 时间窗作用于 clearedAt（历史页语义）。
  const filtered = useMemo(
    () =>
      items.filter(
        (alert) =>
          (!filter.severity || alert.severity === filter.severity) &&
          withinRange(alert.clearedAt, filter.from, filter.to) &&
          matchesKeyword(
            rowSearchText(alert, [
              formatLocalDateTime(alert.firstSeenAt),
              formatLocalDateTime(alert.lastSeenAt),
              formatLocalDateTime(alert.clearedAt),
            ]),
            filter.keyword ?? "",
          ),
      ),
    [items, filter.severity, filter.from, filter.to, filter.keyword],
  );

  const sorted = useSortedRows(filtered, sort, accessors);
  const lastPage = Math.max(0, Math.ceil(sorted.length / Math.max(1, size)) - 1);

  useEffect(() => {
    if (page > lastPage) onPageChange(lastPage);
  }, [page, lastPage, onPageChange]);

  const pageItems = sorted.slice(page * size, page * size + size);

  return (
    <section className="alert-card" aria-labelledby="history-title">
      <div className="alert-card-header">
        <div>
          <h2 className="section-title" id="history-title">{t("alerts.history.title")}</h2>
          <p className="section-caption">
            {t("alerts.active.summary", { total: sorted.length, page: page + 1, size })}
          </p>
        </div>
      </div>

      <AlertFilterBar
        filter={filter}
        onChange={onFilterChange}
        matched={filtered.length}
        loaded={items.length}
        truncated={truncated}
      />

      <div className="table-scroll" tabIndex={0} aria-label={t("alerts.history.scrollAria")}>
        <table className="alert-table">
          <caption className="sr-only">{t("alerts.history.caption")}</caption>
          <thead>
            <tr>
              <SortableHeader label={t("alerts.column.id")} ariaSort={ariaSort(sort, "id")} onSort={() => toggle("id")} />
              <SortableHeader label={t("alerts.column.severity")} ariaSort={ariaSort(sort, "severity")} onSort={() => toggle("severity")} />
              <SortableHeader label={t("alerts.column.source")} ariaSort={ariaSort(sort, "source")} onSort={() => toggle("source")} />
              <SortableHeader label={t("alerts.column.type")} ariaSort={ariaSort(sort, "type")} onSort={() => toggle("type")} />
              <SortableHeader label={t("alerts.column.resource")} ariaSort={ariaSort(sort, "resourceId")} onSort={() => toggle("resourceId")} />
              <SortableHeader label={t("alerts.column.message")} ariaSort={ariaSort(sort, "message")} onSort={() => toggle("message")} />
              <SortableHeader label={t("alerts.column.lastSeen")} ariaSort={ariaSort(sort, "lastSeenAt")} onSort={() => toggle("lastSeenAt")} />
              <SortableHeader label={t("alerts.column.occurrenceCount")} ariaSort={ariaSort(sort, "occurrenceCount")} onSort={() => toggle("occurrenceCount")} />
              <SortableHeader label={t("alerts.column.clearedAt")} ariaSort={ariaSort(sort, "clearedAt")} onSort={() => toggle("clearedAt")} />
              <SortableHeader label={t("alerts.column.clearedBy")} ariaSort={ariaSort(sort, "clearedBy")} onSort={() => toggle("clearedBy")} />
            </tr>
          </thead>
          <tbody>
            {pageItems.length === 0 ? (
              <tr>
                <td colSpan={10} className="empty-state">
                  {t("alerts.history.empty")}
                </td>
              </tr>
            ) : (
              pageItems.map((alert) => (
                <tr
                  key={alert.fingerprint}
                  onClick={() => onRowClick?.(alert.id)}
                  className={onRowClick ? "row-clickable" : undefined}
                >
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
          total={sorted.length}
          onPageChange={onPageChange}
          ariaLabel={t("alerts.history.paginationAria")}
        />
      </div>
    </section>
  );
}
