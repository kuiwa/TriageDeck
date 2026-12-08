import React, { useState } from "react";
import type {
  AlertDetailView,
  BriefingDonePayload,
  WeatherThresholdPolicy,
} from "../../../shared/api/types";
import { SEVERITY_ORDER, severityClass, severityLabel } from "../../../shared/severity";
import { formatLocalDateTime } from "../../../shared/datetime";
import { streamBriefing } from "../../../shared/api/apiClient";
import { useI18n, type Translate } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";
import { useWeatherObservations } from "../hooks/useWeatherObservations";
import { TemperatureChart } from "./TemperatureChart";

interface AlertDetailPanelProps {
  detail: AlertDetailView;
  onBack: () => void;
  accessToken: string | null;
  canBriefing: boolean;
}

function formatPayload(payload: unknown): string {
  if (payload == null) return "—";
  try {
    return JSON.stringify(payload, null, 2);
  } catch {
    return String(payload);
  }
}

function asRecord(value: unknown): Record<string, unknown> | null {
  return typeof value === "object" && value !== null && !Array.isArray(value)
    ? value as Record<string, unknown>
    : null;
}

function metricValue(
  payload: Record<string, unknown>,
  key: string,
  unit: string,
  t: Translate,
): string {
  const value = payload[key];
  return typeof value === "number" && Number.isFinite(value)
    ? `${value.toFixed(1)} ${unit}`
    : t("alerts.detail.weather.noData");
}

function thresholdSummary(
  payload: Record<string, unknown>,
  metric: string,
  unit: string,
  t: Translate,
): string {
  const thresholds = asRecord(asRecord(payload.severityThresholds)?.[metric]);
  if (!thresholds) return t("alerts.detail.weather.noThresholds");
  const configured = SEVERITY_ORDER.flatMap((severity) => {
    const value = thresholds[severity];
    return typeof value === "number" && Number.isFinite(value)
      ? [`${severityLabel(t, severity)} ${value} ${unit}`]
      : [];
  });
  return configured.length > 0
    ? configured.join(" · ")
    : t("alerts.detail.weather.noThresholds");
}

function numberMap(node: unknown): Record<string, number> {
  const record = asRecord(node);
  if (!record) return {};
  const result: Record<string, number> = {};
  for (const [key, value] of Object.entries(record)) {
    if (typeof value === "number" && Number.isFinite(value)) {
      result[key] = value;
    }
  }
  return result;
}

/** 从告警 payload 还原生效门限，供曲线参考线使用（无需 weather:configure 权限）。 */
function policyFromPayload(payload: Record<string, unknown>): WeatherThresholdPolicy {
  const effective = asRecord(payload.effectiveThresholds);
  const legacy = asRecord(payload.severityThresholds);
  return {
    temperature: {
      high: numberMap(effective?.temperatureHigh ?? legacy?.temperatureC),
      low: numberMap(effective?.temperatureLow ?? legacy?.temperatureLow),
    },
    precipitation: {
      high: numberMap(effective?.precipitationHigh ?? legacy?.precipitationMm),
    },
  };
}

function WeatherDailySummary({ detail }: { detail: AlertDetailView }) {
  const { t } = useI18n();
  const isWeatherDaily = detail.source === "OPEN_METEO" && detail.type === "WEATHER"
    && detail.eventCode.startsWith("WEATHER_DAILY_");
  const payload = asRecord(detail.latestPayload);
  const weatherDateValue = typeof payload?.weatherDate === "string" ? payload.weatherDate : null;
  // hook 必须无条件调用，因此把启用条件交给 enabled 参数，而不是提前 return。
  const observations = useWeatherObservations(
    isWeatherDaily ? detail.resourceId : null,
    isWeatherDaily ? weatherDateValue : null,
    isWeatherDaily && !!payload,
  );

  if (!isWeatherDaily) return null;
  if (!payload) {
    return (
      <section className="detail-section weather-daily" aria-labelledby="weather-daily-title">
        <h3 className="detail-section-title" id="weather-daily-title">{t("alerts.detail.weather.title")}</h3>
        <p className="detail-caption">{t("alerts.detail.weather.unavailable")}</p>
      </section>
    );
  }

  const weatherDate = weatherDateValue ?? "—";
  const policy = policyFromPayload(payload);
  return (
    <section className="detail-section weather-daily" aria-labelledby="weather-daily-title">
      <div className="weather-daily-heading">
        <h3 className="detail-section-title" id="weather-daily-title">{t("alerts.detail.weather.title")}</h3>
        <span className={`severity-badge ${severityClass(detail.severity)}`}>{detail.severity}</span>
      </div>
      <dl className="weather-daily-grid">
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.city")}</dt>
          <dd>{detail.resourceId}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.businessDate")}</dt>
          <dd>{weatherDate}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.observedAt")}</dt>
          <dd className="cell-mono">
            {formatLocalDateTime(typeof payload.observedAt === "string" ? payload.observedAt : null)}
          </dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.collectedAt")}</dt>
          <dd className="cell-mono">
            {formatLocalDateTime(typeof payload.collectedAt === "string" ? payload.collectedAt : null)}
          </dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.temperature")}</dt>
          <dd>{metricValue(payload, "temperatureC", "°C", t)}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.precipitation")}</dt>
          <dd>{metricValue(payload, "precipitation", "mm", t)}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.temperatureThresholds")}</dt>
          <dd>{thresholdSummary(payload, "temperatureC", "°C", t)}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.weather.precipitationThresholds")}</dt>
          <dd>{thresholdSummary(payload, "precipitationMm", "mm", t)}</dd>
        </div>
      </dl>
      <h4 className="detail-section-title" style={{ marginTop: 16 }}>{t("weather.chart.title")}</h4>
      {observations.isError ? (
        <p className="detail-caption">{t("weather.chart.unavailable")}</p>
      ) : (
        <TemperatureChart
          series={observations.data}
          policy={policy}
          isLoading={observations.isLoading}
        />
      )}
      <p className="detail-caption">{t("alerts.detail.weather.caption")}</p>
    </section>
  );
}

export function AlertDetailPanel({
  detail,
  onBack,
  accessToken,
  canBriefing,
}: AlertDetailPanelProps) {
  const { t } = useI18n();
  const [streaming, setStreaming] = useState(false);
  const [streamText, setStreamText] = useState("");
  const [briefing, setBriefing] = useState<BriefingDonePayload | null>(null);
  const [briefingError, setBriefingError] = useState<unknown>(null);

  const handleBriefing = async () => {
    if (!accessToken) return;
    setStreaming(true);
    setStreamText("");
    setBriefing(null);
    setBriefingError(null);
    try {
      await streamBriefing(accessToken, detail.id, {
        onDelta: (text) => setStreamText((prev) => prev + text),
        onDone: (payload) => setBriefing(payload),
      });
    } catch (error) {
      setBriefingError(error);
    } finally {
      setStreaming(false);
    }
  };

  return (
    <section className="alert-card" aria-labelledby="detail-title">
      <div className="alert-card-header">
        <div>
          <button
            type="button"
            className="button button-quiet button-small"
            onClick={onBack}
            aria-label={t("alerts.detail.backAria")}
          >
            {t("alerts.detail.back")}
          </button>
          <h2 className="section-title" id="detail-title">
            {t("alerts.detail.title")}
          </h2>
          <p className="section-caption">
            {t("alerts.detail.caption", { id: detail.id, status: detail.status })}
          </p>
        </div>
        <div className="detail-header-badges">
          <span
            className={`detail-status ${
              detail.status === "ACTIVE" ? "detail-status-active" : "detail-status-cleared"
            }`}
          >
            {detail.status === "ACTIVE" ? t("alerts.detail.status.active") : t("alerts.detail.status.cleared")}
          </span>
          <span
            className={`severity-badge ${severityClass(detail.severity)}`}
            title={detail.severity}
          >
            {detail.severity}
          </span>
        </div>
      </div>

      <div className="detail-grid">
        <div className="detail-field">
          <dt>{t("alerts.detail.severity")}</dt>
          <dd>{detail.severity}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.source")}</dt>
          <dd className="cell-mono">{detail.source}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.type")}</dt>
          <dd className="cell-mono">{detail.type}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.resource")}</dt>
          <dd className="cell-mono">{detail.resourceId}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.eventCode")}</dt>
          <dd className="cell-mono">{detail.eventCode || "—"}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.occurrenceCount")}</dt>
          <dd>{detail.occurrenceCount}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.fingerprint")}</dt>
          <dd className="cell-mono">{detail.fingerprint}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.firstSeen")}</dt>
          <dd className="cell-mono">{formatLocalDateTime(detail.firstSeenAt)}</dd>
        </div>
        <div className="detail-field">
          <dt>{t("alerts.detail.lastSeen")}</dt>
          <dd className="cell-mono">{formatLocalDateTime(detail.lastSeenAt)}</dd>
        </div>
      </div>

      <WeatherDailySummary detail={detail} />

      <div className="detail-section">
        <h3 className="detail-section-title">{t("alerts.detail.messageTitle")}</h3>
        <p className="detail-message">{detail.message}</p>
      </div>

      <div className="detail-section">
        <h3 className="detail-section-title">{t("alerts.detail.briefingTitle")}</h3>
        <div className="ai-briefing-actions">
          <button
            type="button"
            className="button button-primary"
            onClick={handleBriefing}
            disabled={!canBriefing || streaming || !accessToken}
          >
            {streaming ? t("alerts.detail.briefingGenerating") : t("alerts.detail.briefingGenerate")}
          </button>
          {!canBriefing && (
            <span className="detail-caption">{t("alerts.detail.briefingForbidden")}</span>
          )}
        </div>

        {briefingError !== null && (
          <div className="error-inline" role="alert">{describeApiError(briefingError, t, "errors.briefing")}</div>
        )}

        {streaming && !briefing && streamText && (
          <pre className="ai-briefing-stream">{streamText}</pre>
        )}

        {briefing && (
          <div className="ai-briefing">
            {briefing.degraded && briefing.briefing.summary && (
              <div className="ai-hint ai-hint-warn">
                {t("alerts.detail.briefingDegraded", { summary: briefing.briefing.summary })}
              </div>
            )}
            {([
              ["impact", t("alerts.detail.impact")],
              ["hypotheses", t("alerts.detail.hypotheses")],
              ["actions", t("alerts.detail.actions")],
            ] as const).map(([key, label]) => (
              <div className="ai-briefing-group" key={key}>
                <h4 className="ai-briefing-group-title">{label}</h4>
                {briefing.briefing[key].length === 0 ? (
                  <p className="detail-caption">—</p>
                ) : (
                  <ul className="ai-briefing-list">
                    {briefing.briefing[key].map((item, idx) => (
                      <li key={`${key}-${idx}`}>
                        {item.text}
                        <span className="ai-briefing-meta">
                          {t("alerts.detail.confidence", { value: (item.confidence * 100).toFixed(0) })}
                          {item.priority ? ` · ${item.priority}` : ""}
                        </span>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            ))}
            <p className="detail-caption">
              {t("alerts.detail.briefingMeta", {
                model: briefing.model,
                version: briefing.promptVersion,
              })}
              {briefing.degraded ? t("alerts.detail.briefingDegradedTag") : ""}
            </p>
          </div>
        )}
      </div>

      <div className="detail-section">
        <h3 className="detail-section-title">{t("alerts.detail.mergeTitle")}</h3>
        <p className="detail-caption">
          {t("alerts.detail.mergeRule", { rule: detail.mergeRule })}
        </p>
        <div className="detail-grid">
          <div className="detail-field">
            <dt>source</dt>
            <dd className="cell-mono">{detail.mergeFields.source}</dd>
          </div>
          <div className="detail-field">
            <dt>type</dt>
            <dd className="cell-mono">{detail.mergeFields.type}</dd>
          </div>
          <div className="detail-field">
            <dt>resourceId</dt>
            <dd className="cell-mono">{detail.mergeFields.resourceId}</dd>
          </div>
          <div className="detail-field">
            <dt>eventCode</dt>
            <dd className="cell-mono">{detail.mergeFields.eventCode}</dd>
          </div>
        </div>
      </div>

      <div className="detail-section">
        <h3 className="detail-section-title">{t("alerts.detail.payloadTitle")}</h3>
        <pre className="detail-payload">{formatPayload(detail.latestPayload)}</pre>
      </div>

      {detail.events && detail.events.length > 0 && (
        <div className="detail-section">
          <h3 className="detail-section-title">
            {t("alerts.detail.eventsTitle", { count: detail.events.length })}
          </h3>
          <div className="table-scroll" tabIndex={0} aria-label={t("alerts.detail.eventsScrollAria")}>
            <table className="alert-table">
              <caption className="sr-only">{t("alerts.detail.eventsCaption")}</caption>
              <thead>
                <tr>
                  <th scope="col">{t("alerts.detail.eventTime")}</th>
                  <th scope="col">{t("alerts.detail.eventSeverity")}</th>
                  <th scope="col">{t("alerts.detail.eventIngress")}</th>
                  <th scope="col">{t("alerts.detail.eventMessage")}</th>
                  <th scope="col">{t("alerts.detail.eventId")}</th>
                </tr>
              </thead>
              <tbody>
                {detail.events.map((ev) => (
                  <tr key={ev.id}>
                    <td className="cell-mono">{formatLocalDateTime(ev.occurredAt)}</td>
                    <td>
                      <span className={`severity-badge ${severityClass(ev.severity)}`}>
                        {ev.severity}
                      </span>
                    </td>
                    <td className="cell-mono">{ev.ingress}</td>
                    <td className="cell-message">{ev.message}</td>
                    <td className="cell-mono">{ev.id}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {detail.cleared && (
        <div className="detail-section">
          <h3 className="detail-section-title">{t("alerts.detail.clearedTitle")}</h3>
          <div className="detail-grid">
            <div className="detail-field">
              <dt>{t("alerts.detail.clearedAt")}</dt>
              <dd className="cell-mono">{formatLocalDateTime(detail.cleared.clearedAt)}</dd>
            </div>
            <div className="detail-field">
              <dt>{t("alerts.detail.clearedBy")}</dt>
              <dd>{detail.cleared.clearedBy}</dd>
            </div>
            <div className="detail-field">
              <dt>{t("alerts.detail.clearMode")}</dt>
              <dd>{detail.cleared.clearMode}</dd>
            </div>
            <div className="detail-field">
              <dt>{t("alerts.detail.clearedReason")}</dt>
              <dd>{detail.cleared.clearedReason ?? "—"}</dd>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}