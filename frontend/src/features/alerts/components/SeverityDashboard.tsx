import { SEVERITY_ORDER, severityLabel } from "../../../shared/severity";
import { useI18n } from "../../../shared/i18n";
import type { SeveritySummary } from "../hooks/useSeveritySummary";

interface SeverityDashboardProps {
  summary?: SeveritySummary;
  /** 计数接口不可用时给出可读提示，而不是静默空白 */
  unavailable?: boolean;
}

/**
 * 活动告警按级别的实时数量看板（页面最顶端）。
 * 数字每 10 秒自动刷新，来源见 useSeveritySummary。
 */
export function SeverityDashboard({ summary, unavailable = false }: SeverityDashboardProps) {
  const { t } = useI18n();
  const caption = summary
    ? t("console.severity.caption.total", { total: summary.total })
    : unavailable
      ? t("console.severity.caption.unavailable")
      : t("console.severity.caption.loading");

  return (
    <section className="severity-dashboard" aria-labelledby="severity-dashboard-title">
      <div className="severity-dashboard-head">
        <div>
          <p className="eyebrow">{t("console.eyebrow.live")}</p>
          <h2 className="section-title" id="severity-dashboard-title">{t("console.severity.title")}</h2>
          <p className="section-caption">{caption}</p>
        </div>
        <span className="live-indicator">{t("console.severity.live")}</span>
      </div>
      <dl className="severity-grid">
        {SEVERITY_ORDER.map((severity) => (
          <div className="severity-card" data-severity={severity} key={severity}>
            <dt className="severity-card-label">
              {severityLabel(t, severity)}
              <span className="severity-card-enum">{severity}</span>
            </dt>
            <dd className="severity-card-count">
              {summary ? summary.counts[severity] : "—"}
            </dd>
          </div>
        ))}
      </dl>
    </section>
  );
}
