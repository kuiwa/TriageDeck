import React, { useState } from "react";
import { SEVERITY_ORDER, severityLabel } from "../../../shared/severity";
import { useIngestAlert } from "../hooks/useIngestAlert";
import type { IngestRequest } from "../../../shared/api/types";
import { useI18n, type MessageKey } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

interface IngestFormProps {
  accessToken: string | null;
  canIngest: boolean;
}

function nowLocalInput(): string {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 16);
}

export function IngestForm({ accessToken, canIngest }: IngestFormProps) {
  const { t } = useI18n();
  const [source, setSource] = useState("");
  const [type, setType] = useState("");
  const [resourceId, setResourceId] = useState("");
  const [eventCode, setEventCode] = useState("");
  const [severity, setSeverity] = useState<string>("MEDIUM");
  const [message, setMessage] = useState("");
  const [occurredAt, setOccurredAt] = useState<string>(nowLocalInput());
  const [payloadText, setPayloadText] = useState("");
  const [formError, setFormError] = useState<MessageKey | null>(null);

  const mutation = useIngestAlert(accessToken);

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);

    if (!source.trim() || !type.trim() || !resourceId.trim() || !message.trim()) {
      setFormError("alerts.ingest.required");
      return;
    }

    let payload: Record<string, unknown> | undefined;
    if (payloadText.trim()) {
      try {
        const parsed = JSON.parse(payloadText);
        if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
          setFormError("alerts.ingest.payloadObject");
          return;
        }
        payload = parsed as Record<string, unknown>;
      } catch {
        setFormError("alerts.ingest.payloadInvalid");
        return;
      }
    }

    const request: IngestRequest = {
      source: source.trim(),
      type: type.trim(),
      resourceId: resourceId.trim(),
      eventCode: eventCode.trim() || undefined,
      severity,
      message: message.trim(),
      occurredAt: new Date(occurredAt).toISOString(),
      payload,
    };
    mutation.mutate(request);
  };

  return (
    <section className="ingest-card" aria-labelledby="ingest-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="ingest-title">
            {t("alerts.ingest.title")}
          </h2>
          <p className="section-caption">
            {t("alerts.ingest.caption")}
          </p>
        </div>
      </div>

      {!canIngest && (
        <div className="audit-hint">{t("alerts.ingest.noPermission")}</div>
      )}

      <form className="ingest-form" onSubmit={handleSubmit}>
        <div className="ingest-grid">
          <label className="ingest-field">
            <span className="filter-label">source *</span>
            <input
              className="filter-input"
              value={source}
              onChange={(e) => setSource(e.target.value)}
              maxLength={128}
              placeholder={t("alerts.ingest.sourcePlaceholder")}
            />
          </label>
          <label className="ingest-field">
            <span className="filter-label">type *</span>
            <input
              className="filter-input"
              value={type}
              onChange={(e) => setType(e.target.value)}
              maxLength={128}
              placeholder={t("alerts.ingest.typePlaceholder")}
            />
          </label>
          <label className="ingest-field">
            <span className="filter-label">resourceId *</span>
            <input
              className="filter-input"
              value={resourceId}
              onChange={(e) => setResourceId(e.target.value)}
              maxLength={128}
              placeholder={t("alerts.ingest.resourcePlaceholder")}
            />
          </label>
          <label className="ingest-field">
            <span className="filter-label">eventCode</span>
            <input
              className="filter-input"
              value={eventCode}
              onChange={(e) => setEventCode(e.target.value)}
              maxLength={128}
              placeholder={t("alerts.ingest.optional")}
            />
          </label>
          <label className="ingest-field">
            <span className="filter-label">severity *</span>
            <select
              className="filter-input"
              value={severity}
              onChange={(e) => setSeverity(e.target.value)}
            >
              {SEVERITY_ORDER.map((s) => (
                <option key={s} value={s}>
                  {severityLabel(t, s)} ({s})
                </option>
              ))}
            </select>
          </label>
          <label className="ingest-field">
            <span className="filter-label">occurredAt *</span>
            <input
              className="filter-input"
              type="datetime-local"
              value={occurredAt}
              onChange={(e) => setOccurredAt(e.target.value)}
            />
          </label>
        </div>

        <label className="ingest-field">
          <span className="filter-label">message *</span>
          <textarea
            className="dialog-textarea"
            value={message}
            onChange={(e) => setMessage(e.target.value)}
            maxLength={4000}
            rows={2}
            placeholder={t("alerts.ingest.messagePlaceholder")}
          />
        </label>

        <label className="ingest-field">
          <span className="filter-label">{t("alerts.ingest.payloadLabel")}</span>
          <textarea
            className="dialog-textarea"
            value={payloadText}
            onChange={(e) => setPayloadText(e.target.value)}
            rows={3}
            placeholder='{"latencyMs": 1200, "endpoint": "/pay"}'
          />
        </label>

        <div className="ingest-actions">
          <button
            type="submit"
            className="button button-primary"
            disabled={!canIngest || mutation.isPending}
          >
            {mutation.isPending ? t("alerts.ingest.submitting") : t("alerts.ingest.submit")}
          </button>
          {formError && <span className="error-inline" role="alert">{t(formError)}</span>}
          {mutation.isError && (
            <span className="error-inline" role="alert">{describeApiError(mutation.error, t, "errors.ingestAlert")}</span>
          )}
        </div>
      </form>

      {mutation.data && (
        <div className="ingest-result" role="status">
          {t("alerts.ingest.result", {
            created: mutation.data.created ? t("alerts.ingest.created") : t("alerts.ingest.merged"),
            id: mutation.data.id,
            count: mutation.data.occurrenceCount,
            severity: mutation.data.severity,
          })}
        </div>
      )}
    </section>
  );
}