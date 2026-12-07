import React from "react";
import { WeatherRulesPanel } from "./WeatherRulesPanel";
import { WeatherCollectPanel } from "./WeatherCollectPanel";
import { useI18n } from "../../../shared/i18n";

export function WeatherPage({
  accessToken,
  canConfigure,
  permissionsLoading,
}: {
  accessToken: string | null;
  canConfigure: boolean;
  permissionsLoading: boolean;
}) {
  const { t } = useI18n();

  return (
    <>
      <section className="dashboard-heading" aria-labelledby="weather-title">
        <div>
          <p className="eyebrow">{t("console.eyebrow.weather")}</p>
          <h2 className="page-title" id="weather-title">{t("weather.title")}</h2>
          <p className="page-description">
            {t("weather.description")}
          </p>
        </div>
      </section>
      <div style={{ display: "flex", flexDirection: "column", gap: "16px" }}>
        <WeatherRulesPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
        <WeatherCollectPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
      </div>
    </>
  );
}