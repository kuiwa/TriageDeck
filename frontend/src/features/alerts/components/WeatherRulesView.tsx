import React from "react";
import type { WeatherRulesView } from "../../../shared/api/types";
import { SEVERITY_ORDER, severityLabel } from "../../../shared/severity";
import { useI18n } from "../../../shared/i18n";

interface WeatherRulesViewProps {
  rules: WeatherRulesView;
}

export function WeatherRulesView({ rules }: WeatherRulesViewProps) {
  const { t } = useI18n();

  return (
    <div className="weather-rules-grid">
      {SEVERITY_ORDER.map((s) => (
        <div key={s} className="weather-rule-row">
          <span className="weather-rule-label">{severityLabel(t, s)} ({s})</span>
          <div className="weather-rule-metrics">
            <span>{t("weather.rules.value", { value: rules.temperatureC[s] ?? "—" })}</span>
            <span>{t("weather.rules.valuePrecip", { value: rules.precipitationMm[s] ?? "—" })}</span>
          </div>
        </div>
      ))}
    </div>
  );
}