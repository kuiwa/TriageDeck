import React, { useCallback } from "react";
import { SEVERITY_ORDER, severityLabel } from "../../../shared/severity";
import { useI18n } from "../../../shared/i18n";
import type { AlertsQueryParams } from "../hooks/useAlerts";

interface AlertFilterBarProps {
  filter: AlertsQueryParams;
  onChange: (next: Partial<AlertsQueryParams>) => void;
  /** 当前过滤后的条数。 */
  matched: number;
  /** 已加载的数据集条数。 */
  loaded: number;
  /** 是否因页数上限只加载了部分数据。 */
  truncated: boolean;
}

/**
 * 活动/历史告警共用的过滤栏：只保留 severity、两个时间窗和单一全字段搜索框。
 * 输入即过滤，不触发任何后端请求（数据已在浏览器内）。
 */
export function AlertFilterBar({ filter, onChange, matched, loaded, truncated }: AlertFilterBarProps) {
  const { t } = useI18n();

  const handleSeverityChange = useCallback(
    (e: React.ChangeEvent<HTMLSelectElement>) => {
      onChange({ severity: e.target.value || undefined });
    },
    [onChange],
  );
  const handleFromChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => onChange({ from: e.target.value || undefined }),
    [onChange],
  );
  const handleToChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => onChange({ to: e.target.value || undefined }),
    [onChange],
  );
  const handleKeywordChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => onChange({ keyword: e.target.value || undefined }),
    [onChange],
  );
  const handleReset = useCallback(() => {
    onChange({ severity: undefined, from: undefined, to: undefined, keyword: undefined });
  }, [onChange]);

  const hasActiveFilter = Boolean(filter.severity || filter.from || filter.to || filter.keyword);

  return (
    <div className="audit-filter">
      <div className="filter-row">
        <span className="filter-label">{t("alerts.filter.severity")}</span>
        <select
          className="filter-input"
          value={filter.severity ?? ""}
          onChange={handleSeverityChange}
        >
          <option value="">{t("common.value.all")}</option>
          {SEVERITY_ORDER.map((s) => (
            <option key={s} value={s}>
              {severityLabel(t, s)} ({s})
            </option>
          ))}
        </select>
        <span className="filter-label">{t("alerts.filter.from")}</span>
        <input
          className="filter-input"
          type="datetime-local"
          value={filter.from ?? ""}
          onChange={handleFromChange}
        />
        <span className="filter-label">{t("alerts.filter.to")}</span>
        <input
          className="filter-input"
          type="datetime-local"
          value={filter.to ?? ""}
          onChange={handleToChange}
        />
        <span className="filter-label">{t("alerts.filter.search")}</span>
        <input
          className="filter-input filter-input-wide"
          type="search"
          value={filter.keyword ?? ""}
          onChange={handleKeywordChange}
          placeholder={t("alerts.filter.searchPlaceholder")}
          aria-label={t("alerts.filter.searchPlaceholder")}
        />
        {hasActiveFilter && (
          <button type="button" className="button button-quiet button-small" onClick={handleReset}>
            {t("alerts.filter.reset")}
          </button>
        )}
      </div>
      <p className="filter-summary">
        {t("alerts.filter.matchCount", { matched, loaded })}
        {truncated ? ` · ${t("alerts.filter.truncated")}` : ""}
      </p>
    </div>
  );
}
