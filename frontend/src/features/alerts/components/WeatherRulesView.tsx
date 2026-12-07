import React from "react";
import type { WeatherRulesView } from "../../../shared/api/types";
import { SEVERITY_ORDER, SEVERITY_LABELS } from "../../../shared/severity";

interface WeatherRulesViewProps {
  rules: WeatherRulesView;
}

export function WeatherRulesView({ rules }: WeatherRulesViewProps) {
  return (
    <div className="weather-rules-grid">
      {SEVERITY_ORDER.map((s) => (
        <div key={s} className="weather-rule-row">
          <span className="weather-rule-label">{SEVERITY_LABELS[s]} ({s})</span>
          <div className="weather-rule-metrics">
            <span>气温 ≥ {rules.temperatureC[s] ?? "—"}°C</span>
            <span>· 降水 ≥ {rules.precipitationMm[s] ?? "—"}mm</span>
          </div>
        </div>
      ))}
    </div>
  );
}