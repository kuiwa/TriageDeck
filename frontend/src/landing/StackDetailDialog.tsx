import { useEffect, useRef } from "react";
import { useI18n } from "../shared/i18n";
import type { StackDetail } from "./stackDetails";

interface StackDetailDialogProps {
  name: string;
  detail: StackDetail;
  onClose: () => void;
}

function AlertsPreview() {
  const { t } = useI18n();
  return (
    <div className="stack-preview">
      <div className="stack-preview-toolbar">
        <span className="stack-preview-pill">{t("landing.stack.detail.previewAlerts")}</span>
      </div>
      <table className="stack-preview-table">
        <thead>
          <tr>
            <th>{t("landing.stack.detail.previewSeverity")}</th>
            <th>{t("landing.stack.detail.previewSource")}</th>
            <th>{t("landing.stack.detail.previewLastSeen")}</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td><span className="severity-badge severity-critical">CRITICAL</span></td>
            <td>payment-api</td>
            <td>12:04:11</td>
          </tr>
          <tr>
            <td><span className="severity-badge severity-high">HIGH</span></td>
            <td>OPEN_METEO</td>
            <td>12:00:00</td>
          </tr>
          <tr>
            <td><span className="severity-badge severity-medium">MEDIUM</span></td>
            <td>auth-service</td>
            <td>11:58:32</td>
          </tr>
        </tbody>
      </table>
    </div>
  );
}

function WeatherPreview() {
  const { t } = useI18n();
  return (
    <div className="stack-preview">
      <div className="stack-preview-toolbar">
        <span className="stack-preview-pill">{t("landing.stack.detail.previewWeather")}</span>
      </div>
      <svg viewBox="0 0 100 16" className="stack-preview-band" role="img" aria-label="threshold bands">
        <rect x="0" y="0" width="42" height="16" className="band band-critical" />
        <rect x="42" y="0" width="18" height="16" className="band band-medium" />
        <rect x="60" y="0" width="22" height="16" className="band band-low" />
        <rect x="82" y="0" width="18" height="16" className="band band-high" />
      </svg>
      <svg viewBox="0 0 100 30" className="stack-preview-line" role="img" aria-label="temperature curve">
        <polyline points="0,22 14,20 28,17 42,12 56,9 70,13 84,7 100,5" />
      </svg>
    </div>
  );
}

function PipelinePreview() {
  const { t } = useI18n();
  const steps = [
    t("landing.stack.detail.previewIngest"),
    t("landing.stack.detail.previewRule"),
    t("landing.stack.detail.previewAlert"),
    t("landing.stack.detail.previewAudit"),
  ];
  return (
    <div className="stack-preview">
      <div className="stack-preview-toolbar">
        <span className="stack-preview-pill">{t("landing.stack.detail.previewFlow")}</span>
      </div>
      <ol className="stack-preview-flow">
        {steps.map((step) => (
          <li key={step}>{step}</li>
        ))}
      </ol>
    </div>
  );
}

/** 技术栈详情弹层：左侧代码片段，右侧界面/流程预览（纯 CSS + SVG，无外部素材）。 */
export function StackDetailDialog({ name, detail, onClose }: StackDetailDialogProps) {
  const { t } = useI18n();
  const closeRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    closeRef.current?.focus();
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    document.addEventListener("keydown", onKeyDown);
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", onKeyDown);
      document.body.style.overflow = previous;
    };
  }, [onClose]);

  return (
    <div className="stack-dialog-overlay" onClick={onClose}>
      <div
        className="stack-dialog"
        role="dialog"
        aria-modal="true"
        aria-label={t("landing.stack.detail.dialogAria", { name })}
        onClick={(event) => event.stopPropagation()}
      >
        <header className="stack-dialog-header">
          <h3>{name}</h3>
          <button
            ref={closeRef}
            type="button"
            className="button button-quiet button-small"
            onClick={onClose}
            aria-label={t("landing.stack.detail.close")}
          >
            ✕
          </button>
        </header>
        <div className="stack-dialog-body">
          <section className="stack-dialog-code" aria-label={t("landing.stack.detail.code")}>
            <h4>{t("landing.stack.detail.code")}</h4>
            <pre>
              <code data-language={detail.language}>{detail.snippet}</code>
            </pre>
          </section>
          <section className="stack-dialog-preview" aria-label={t("landing.stack.detail.preview")}>
            <h4>{t("landing.stack.detail.preview")}</h4>
            {detail.preview === "alerts" ? <AlertsPreview /> : null}
            {detail.preview === "weather" ? <WeatherPreview /> : null}
            {detail.preview === "pipeline" ? <PipelinePreview /> : null}
            <p className="landing-hint">{t("landing.stack.detail.note")}</p>
          </section>
        </div>
      </div>
    </div>
  );
}
