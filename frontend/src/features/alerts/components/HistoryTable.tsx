import React, { useCallback, useEffect, useMemo, useState } from "react";
import type { AlertHistoryView } from "../../../shared/api/types";
import type { AlertsQueryParams } from "../../../features/alerts/hooks/useAlerts";
import { Pagination } from "../../../shared/components/Pagination";
import { SEVERITY_LABELS, SEVERITY_ORDER, severityClass } from "../../../shared/severity";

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
  const [filterSeverity, setFilterSeverity] = useState<string | undefined>();
  const [filterSource, setFilterSource] = useState<string | undefined>();
  const [filterClearedBy, setFilterClearedBy] = useState<string | undefined>();
  const [filterKeyword, setFilterKeyword] = useState<string | undefined>();
  const [filterFrom, setFilterFrom] = useState<string | undefined>();
  const [filterTo, setFilterTo] = useState<string | undefined>();

  // 与父组件传入的 filter 同步，切换标签时不丢失过滤条件
  useEffect(() => {
    setFilterSeverity(filter?.severity);
    setFilterSource(filter?.source);
    setFilterClearedBy(filter?.clearedBy);
    setFilterKeyword(filter?.keyword);
    setFilterFrom(filter?.from);
    setFilterTo(filter?.to);
  }, [filter]);

  const hasActiveFilter = useMemo(
    () =>
      Boolean(
        filterSeverity ||
          filterSource ||
          filterClearedBy ||
          filterKeyword ||
          filterFrom ||
          filterTo,
      ),
    [filterSeverity, filterSource, filterClearedBy, filterKeyword, filterFrom, filterTo],
  );

  const handleSeverityChange = useCallback(
    (e: React.ChangeEvent<HTMLSelectElement>) => {
      const v = e.target.value;
      setFilterSeverity(v || undefined);
      onFilterChange?.({ severity: v || undefined });
    },
    [onFilterChange],
  );
  const handleSourceChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      setFilterSource(v || undefined);
      onFilterChange?.({ source: v || undefined });
    },
    [onFilterChange],
  );
  const handleClearedByChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      setFilterClearedBy(v || undefined);
      onFilterChange?.({ keyword: undefined, clearedBy: v || undefined });
    },
    [onFilterChange],
  );
  const handleKeywordChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value.trim();
      setFilterKeyword(v || undefined);
      onFilterChange?.({ keyword: v || undefined, clearedBy: undefined });
    },
    [onFilterChange],
  );
  const handleFromChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value || undefined;
      setFilterFrom(v);
      onFilterChange?.({ from: v });
    },
    [onFilterChange],
  );
  const handleToChange = useCallback(
    (e: React.ChangeEvent<HTMLInputElement>) => {
      const v = e.target.value || undefined;
      setFilterTo(v);
      onFilterChange?.({ to: v });
    },
    [onFilterChange],
  );
  const handleReset = useCallback(() => {
    setFilterSeverity(undefined);
    setFilterSource(undefined);
    setFilterClearedBy(undefined);
    setFilterKeyword(undefined);
    setFilterFrom(undefined);
    setFilterTo(undefined);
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
          <h2 className="section-title" id="history-title">历史告警</h2>
          <p className="section-caption">
            共 {total} 条 <span aria-hidden="true">·</span> 第 {page + 1} 页 <span aria-hidden="true">·</span> 每页 {size} 条
          </p>
        </div>
      </div>

      {onFilterChange && (
        <div className="audit-filter">
          <div className="filter-row">
            <span className="filter-label">级别</span>
            <select
              className="filter-input"
              value={filterSeverity ?? ""}
              onChange={handleSeverityChange}
            >
              <option value="">全部</option>
              {SEVERITY_ORDER.map((s) => (
                <option key={s} value={s}>
                  {SEVERITY_LABELS[s]} ({s})
                </option>
              ))}
            </select>
            <span className="filter-label">来源</span>
            <input
              className="filter-input"
              type="text"
              value={filterSource ?? ""}
              onChange={handleSourceChange}
              placeholder="来源系统（精确匹配）"
            />
            <span className="filter-label">处理人</span>
            <input
              className="filter-input"
              type="text"
              value={filterClearedBy ?? ""}
              onChange={handleClearedByChange}
              placeholder="清除人（精确匹配）"
            />
            <span className="filter-label">关键字</span>
            <input
              className="filter-input"
              type="text"
              value={filterKeyword ?? ""}
              onChange={handleKeywordChange}
              placeholder="告警内容（模糊匹配）"
            />
            <span className="filter-label">起</span>
            <input
              className="filter-input"
              type="datetime-local"
              value={filterFrom ?? ""}
              onChange={handleFromChange}
            />
            <span className="filter-label">止</span>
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
                重置筛选
              </button>
            )}
          </div>
        </div>
      )}

      <div className="table-scroll" tabIndex={0} aria-label="历史告警列表，可横向滚动">
        <table className="alert-table">
          <caption className="sr-only">历史告警列表</caption>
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
              <th scope="col">清除时间</th>
              <th scope="col">清除人</th>
            </tr>
          </thead>
          <tbody>
            {items.length === 0 ? (
              <tr>
                <td colSpan={10} className="empty-state">
                  暂无历史告警。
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
                  <td className="cell-mono">{alert.lastSeenAt}</td>
                  <td className="cell-mono">{alert.occurrenceCount}</td>
                  <td className="cell-mono">{alert.clearedAt}</td>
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
          ariaLabel="历史告警分页"
        />
      </div>
    </section>
  );
}