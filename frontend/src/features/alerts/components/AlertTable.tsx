import React, { useCallback, useMemo, useState } from "react";
import type { AlertView } from "../../../shared/api/types";
import type { AlertsQueryParams } from "../../../features/alerts/hooks/useAlerts";
import { Pagination } from "../../../shared/components/Pagination";
import { SEVERITY_ORDER, severityClass, severityLabel } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

interface AlertsProps {
  items: AlertView[];
  total: number;
  page: number;
  size: number;
  canClear: boolean;
  onClear: (alertId: string, reason?: string | null) => Promise<void>;
  onPageChange: (page: number) => void;
  /** 点击行进入详情页 */
  onRowClick?: (alertId: string) => void;
  /** 当前生效的过滤条件（用于与内部状态同步，切换标签时不丢失） */
  filter?: AlertsQueryParams;
  /** 过滤条件变化时回调；不传则不显示过滤栏 */
  onFilterChange?: (next: Partial<AlertsQueryParams>) => void;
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
  total,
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
  const [clearDialog, setClearDialog] = React.useState<{
    open: boolean;
    alertId: string;
  } | null>(null);
  const [clearError, setClearError] = React.useState<unknown>(null);

  // 受控组件：过滤值直接从父组件传入的 filter 读取，组件内部不再另存一份状态，
  // 避免「父状态 + 子状态」双份存储导致的切换标签错乱。
  const filterSeverity = filter?.severity ?? "";
  const filterSource = filter?.source ?? "";
  const filterFrom = filter?.from ?? "";
  const filterTo = filter?.to ?? "";

  const hasActiveFilter = useMemo(
    () => Boolean(filter?.severity || filter?.source || filter?.from || filter?.to),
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
    onFilterChange?.({ severity: undefined, source: undefined, from: undefined, to: undefined });
  }, [onFilterChange]);

  const handleClearClick = async (alertId: string) => {
    setClearError(null);
    try {
      await onClear(alertId, null);
    } catch (error) {
      setClearError(error);
    }
  };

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

      <div className="table-scroll" tabIndex={0} aria-label={t("alerts.active.scrollAria")}>
        <table className="alert-table">
          <caption className="sr-only">{t("alerts.active.caption")}</caption>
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
              {canClear && <th scope="col">{t("alerts.column.action")}</th>}
            </tr>
          </thead>
          <tbody>
            {items.length === 0 ? (
              <tr>
                <td colSpan={canClear ? 9 : 8} className="empty-state">
                  {t("alerts.active.empty")}
                </td>
              </tr>
            ) : (
              items.map((alert) => (
                <tr
                  key={alert.fingerprint}
                  onClick={() => onRowClick?.(alert.id)}
                  className={onRowClick ? "row-clickable" : undefined}
                >
                  <td className="cell-mono cell-id">
                    {alert.id}
                  </td>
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
                          setClearDialog({ open: true, alertId: alert.id });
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
          total={total}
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