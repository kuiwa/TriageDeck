import React, { useCallback, useEffect, useMemo, useState } from "react";
import type { AlertView } from "../../../shared/api/types";
import type { AlertsQueryParams } from "../../../features/alerts/hooks/useAlerts";
import { Pagination } from "../../../shared/components/Pagination";
import { SortableHeader } from "../../../shared/components/SortableHeader";
import { SEVERITY_ORDER, severityClass } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { matchesKeyword, rowSearchText, withinRange } from "../../../shared/table/filterRows";
import { ariaSort, useSortedRows, useTableSort, type SortValue } from "../../../shared/table/useTableSort";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";
import { AlertFilterBar } from "./AlertFilterBar";

type ActiveSortKey =
  | "id"
  | "severity"
  | "source"
  | "type"
  | "resourceId"
  | "message"
  | "lastSeenAt"
  | "occurrenceCount";

interface AlertsProps {
  /** 全量数据集（已按页拉全），过滤/排序/分页都在本组件内完成。 */
  items: AlertView[];
  /** 数据集是否因页数上限被截断。 */
  truncated?: boolean;
  page: number;
  size: number;
  canClear: boolean;
  onClear: (alertId: string, reason?: string | null) => Promise<void>;
  onPageChange: (page: number) => void;
  /** 点击行进入详情页 */
  onRowClick?: (alertId: string) => void;
  filter: AlertsQueryParams;
  onFilterChange: (next: Partial<AlertsQueryParams>) => void;
}

interface ClearDialogProps {
  open: boolean;
  onClose: () => void;
  onConfirm: (reason: string | null) => void;
  alertId: string;
}

function ClearDialog({ open, onClose, onConfirm, alertId }: ClearDialogProps) {
  const { t } = useI18n();
  const [reason, setReason] = React.useState("");
  const [loading, setLoading] = React.useState(false);

  if (!open) return null;

  return (
    <div className="dialog-overlay" onClick={onClose}>
      <div className="dialog" onClick={(e) => e.stopPropagation()}>
        <h3 className="dialog-title">{t("alerts.clear.dialogTitle")}</h3>
        <p className="dialog-caption">{t("alerts.clear.alertId", { id: alertId })}</p>
        <label className="dialog-label">{t("alerts.clear.reasonLabel")}</label>
        <textarea
          className="dialog-textarea"
          value={reason}
          onChange={(e) => setReason(e.target.value)}
          placeholder={t("alerts.clear.reasonPlaceholder")}
        />
        <div className="dialog-actions">
          <button className="button button-quiet" onClick={onClose} disabled={loading}>
            {t("alerts.clear.cancel")}
          </button>
          <button
            className="button button-danger"
            onClick={() => {
              setLoading(true);
              onConfirm(reason || null);
            }}
            disabled={loading}
          >
            {loading ? t("alerts.clear.confirming") : t("alerts.clear.confirm")}
          </button>
        </div>
      </div>
    </div>
  );
}

export function AlertTable({
  items,
  truncated = false,
  page,
  size,
  canClear,
  onClear,
  onPageChange,
  onRowClick,
  filter,
  onFilterChange,
}: AlertsProps) {
  const { t } = useI18n();
  const [clearDialog, setClearDialog] = useState<{ alertId: string } | null>(null);
  const [clearError, setClearError] = useState<unknown>(null);

  const { sort, toggle } = useTableSort<ActiveSortKey>("lastSeenAt", "desc");

  const accessors = useMemo<Record<ActiveSortKey, (alert: AlertView) => SortValue>>(
    () => ({
      id: (a) => a.id,
      severity: (a) => SEVERITY_ORDER.indexOf(a.severity as (typeof SEVERITY_ORDER)[number]),
      source: (a) => a.source,
      type: (a) => a.type,
      resourceId: (a) => a.resourceId,
      message: (a) => a.message,
      lastSeenAt: (a) => a.lastSeenAt,
      occurrenceCount: (a) => a.occurrenceCount,
    }),
    [],
  );

  const filtered = useMemo(
    () =>
      items.filter(
        (alert) =>
          (!filter.severity || alert.severity === filter.severity) &&
          withinRange(alert.lastSeenAt, filter.from, filter.to) &&
          matchesKeyword(
            rowSearchText(alert, [
              formatLocalDateTime(alert.firstSeenAt),
              formatLocalDateTime(alert.lastSeenAt),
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

  const handleConfirmClear = async (reason: string | null) => {
    if (!clearDialog) return;
    setClearError(null);
    try {
      await onClear(clearDialog.alertId, reason);
      setClearDialog(null);
    } catch (error) {
      setClearError(error);
    }
  };

  return (
    <section className="alert-card" aria-labelledby="alerts-title">
      <div className="alert-card-header">
        <div>
          <h2 className="section-title" id="alerts-title">{t("alerts.active.title")}</h2>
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

      <div className="table-scroll" tabIndex={0} aria-label={t("alerts.active.scrollAria")}>
        <table className="alert-table">
          <caption className="sr-only">{t("alerts.active.caption")}</caption>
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
              {canClear && <th scope="col">{t("alerts.column.action")}</th>}
            </tr>
          </thead>
          <tbody>
            {pageItems.length === 0 ? (
              <tr>
                <td colSpan={canClear ? 9 : 8} className="empty-state">
                  {t("alerts.active.empty")}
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
                  {canClear && (
                    <td className="cell-action">
                      <button
                        className="button button-quiet button-small"
                        onClick={(e) => {
                          e.stopPropagation();
                          setClearDialog({ alertId: alert.id });
                        }}
                        disabled={!!clearDialog}
                      >
                        {t("alerts.clear.action")}
                      </button>
                    </td>
                  )}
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
          ariaLabel={t("alerts.active.paginationAria")}
        />
      </div>
      {clearDialog && (
        <ClearDialog
          open
          alertId={clearDialog.alertId}
          onClose={() => setClearDialog(null)}
          onConfirm={handleConfirmClear}
        />
      )}
      {clearError !== null && (
        <div className="error-toast">{describeApiError(clearError, t, "errors.clearAlert")}</div>
      )}
    </section>
  );
}
