import React, { useEffect, useMemo, useState } from "react";
import { WeatherRulesPanel } from "./WeatherRulesPanel";
import { WeatherCollectPanel } from "./WeatherCollectPanel";
import { WeatherLocationsPanel } from "./WeatherLocationsPanel";
import { TemperatureChart } from "./TemperatureChart";
import { useWeatherLocations } from "../hooks/useWeatherLocations";
import { useWeatherObservations } from "../hooks/useWeatherObservations";
import { useWeatherRules } from "../hooks/useWeatherRules";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

/** 业务日期（Asia/Shanghai），与后端默认一致。 */
function businessToday(): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Shanghai" }).format(new Date());
}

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
  const { locations } = useWeatherLocations(canConfigure);
  const [chartCity, setChartCity] = useState("");
  const [chartDate, setChartDate] = useState(businessToday());

  useEffect(() => {
    if (chartCity === "" && locations.length > 0) {
      setChartCity(locations[0].location);
    }
  }, [locations, chartCity]);

  const { rules } = useWeatherRules(accessToken, canConfigure);
  const observations = useWeatherObservations(chartCity || null, chartDate, canConfigure);

  const policy = useMemo(() => {
    if (!rules) return null;
    return rules.effective[chartCity] ?? rules.defaults;
  }, [rules, chartCity]);

  return (
    <>
      <section className="dashboard-heading" aria-labelledby="weather-title">
        <div>
          <p className="eyebrow">{t("console.eyebrow.weather")}</p>
          <h2 className="page-title" id="weather-title">{t("weather.title")}</h2>
          <p className="page-description">{t("weather.description")}</p>
        </div>
      </section>
      <div style={{ display: "flex", flexDirection: "column", gap: "16px" }}>
        <WeatherRulesPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
        <WeatherLocationsPanel
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
        <section className="alert-card" aria-labelledby="weather-chart-title">
          <div className="audit-card-header">
            <div>
              <h2 className="section-title" id="weather-chart-title">{t("weather.chart.title")}</h2>
              <p className="section-caption">{t("weather.chart.description")}</p>
            </div>
          </div>
          <div className="filter-row" style={{ marginBottom: 12 }}>
            <span className="filter-label">{t("weather.chart.city")}</span>
            <select
              className="filter-input"
              value={chartCity}
              onChange={(e) => setChartCity(e.target.value)}
              disabled={locations.length === 0}
            >
              {locations.length === 0 && <option value="">{t("weather.chart.noCities")}</option>}
              {locations.map((entry) => (
                <option key={entry.location} value={entry.location}>{entry.location}</option>
              ))}
            </select>
            <span className="filter-label">{t("weather.chart.date")}</span>
            <input
              className="filter-input"
              type="date"
              value={chartDate}
              onChange={(e) => setChartDate(e.target.value)}
            />
          </div>
          {observations.isError ? (
            <div className="error-inline" role="alert">
              {describeApiError(observations.error, t, "errors.weatherObservations")}
            </div>
          ) : (
            <TemperatureChart
              series={observations.data}
              policy={policy}
              isLoading={observations.isLoading}
            />
          )}
        </section>
        <WeatherCollectPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
      </div>
    </>
  );
}
