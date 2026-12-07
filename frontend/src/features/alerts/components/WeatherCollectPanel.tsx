import React, { useState } from "react";
import type { WeatherCollectResult } from "../../../shared/api/apiClient";
import { useWeatherCollect } from "../hooks/useWeatherCollect";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

interface WeatherCollectPanelProps {
  accessToken: string | null;
  canConfigure: boolean;
  permissionsLoading: boolean;
}

export function WeatherCollectPanel({
  accessToken,
  canConfigure,
  permissionsLoading,
}: WeatherCollectPanelProps) {
  const { t } = useI18n();
  const [result, setResult] = useState<WeatherCollectResult | null>(null);
  const [error, setError] = useState<unknown>(null);

  const collect = useWeatherCollect(accessToken);

  const handleCollect = async () => {
    setResult(null);
    setError(null);
    try {
      setResult(await collect.mutateAsync());
    } catch (err) {
      setError(err);
    }
  };

  const disabled = permissionsLoading || !canConfigure || !accessToken || collect.isPending;

  return (
    <section className="alert-card" aria-labelledby="weather-collect-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-collect-title">{t("weather.collect.title")}</h2>
          <p className="section-caption">
            {t("weather.collect.caption")}
          </p>
        </div>
      </div>
      <div className="ingest-actions">
        <button
          type="button"
          className="button button-primary"
          onClick={handleCollect}
          disabled={disabled}
          title={
            permissionsLoading
              ? t("weather.collect.loadingPermissionsTitle")
              : canConfigure
                ? undefined
                : t("weather.collect.noPermissionTitle")
          }
        >
          {collect.isPending ? t("weather.collect.collecting") : t("weather.collect.button")}
        </button>
        {permissionsLoading ? (
          <span className="detail-caption" role="note">{t("weather.collect.loadingPermissions")}</span>
        ) : (
          !canConfigure && (
            <span className="detail-caption" role="note">
              {t("weather.collect.noPermission")}
            </span>
          )
        )}
      </div>
      {result && (
        <div style={{ marginTop: 12 }}>
          {result.count === 0 ? (
            <div className="detail-caption">{t("weather.collect.noLocations")}</div>
          ) : (
            <div className="detail-caption">
              {t("weather.collect.result", {
                count: result.count,
                succeeded: result.succeeded,
                failed: result.failed,
              })}
            </div>
          )}
          {result.failures.length > 0 && (
            <ul className="detail-caption" style={{ margin: "8px 0 0 18px" }}>
              {result.failures.map((failure) => (
                <li key={failure.location}>
                  {t("weather.collect.failure", {
                    location: failure.location,
                    reason: failure.reason,
                  })}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
      {error !== null && <div className="error-inline" role="alert" style={{ marginTop: 12 }}>{describeApiError(error, t, "errors.weatherCollect")}</div>}
    </section>
  );
}