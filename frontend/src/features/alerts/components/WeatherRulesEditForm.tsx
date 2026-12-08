import React, { useCallback, useMemo, useState } from "react";
import type {
  WeatherRulesUpdateRequest,
  WeatherRulesView,
  WeatherThresholdPolicy,
} from "../../../shared/api/types";
import { severityLabel } from "../../../shared/severity";
import {
  CONFIGURABLE_SEVERITIES,
  isHighMonotonic,
  isLowMonotonic,
  isPrecipitationValid,
  PRECIPITATION_MAX,
  TEMPERATURE_MAX,
  TEMPERATURE_MIN,
} from "../../../shared/weatherThresholds";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";
import { ThresholdBandChart } from "./ThresholdBandChart";

const DEFAULT_CITY = "__default__";

const DEFAULT_POLICY: WeatherThresholdPolicy = {
  temperature: {
    high: { LOW: 30, MEDIUM: 35, HIGH: 38, CRITICAL: 40 },
    low: { LOW: 10, MEDIUM: 5, HIGH: 0, CRITICAL: -5 },
  },
  precipitation: { high: { LOW: 5, MEDIUM: 10, HIGH: 20, CRITICAL: 50 } },
};

type Direction = "high" | "low";

interface Section {
  key: string;
  titleKey: "weather.rules.temperatureHighHeading"
    | "weather.rules.temperatureLowHeading"
    | "weather.rules.precipitationHeading";
  metric: "temperature" | "precipitation";
  direction: Direction;
  min: number;
  max: number;
  step: number;
  unit: string;
}

const SECTIONS: readonly Section[] = [
  {
    key: "temperature-high",
    titleKey: "weather.rules.temperatureHighHeading",
    metric: "temperature",
    direction: "high",
    min: TEMPERATURE_MIN,
    max: TEMPERATURE_MAX,
    step: 0.5,
    unit: "°C",
  },
  {
    key: "temperature-low",
    titleKey: "weather.rules.temperatureLowHeading",
    metric: "temperature",
    direction: "low",
    min: TEMPERATURE_MIN,
    max: TEMPERATURE_MAX,
    step: 0.5,
    unit: "°C",
  },
  {
    key: "precipitation-high",
    titleKey: "weather.rules.precipitationHeading",
    metric: "precipitation",
    direction: "high",
    min: 0,
    max: PRECIPITATION_MAX,
    step: 0.5,
    unit: "mm",
  },
];

function seriesOf(
  policy: WeatherThresholdPolicy,
  metric: Section["metric"],
  direction: Direction,
): Record<string, number> {
  return metric === "temperature"
    ? policy.temperature[direction]
    : policy.precipitation.high;
}

function withSeries(
  policy: WeatherThresholdPolicy,
  metric: Section["metric"],
  direction: Direction,
  series: Record<string, number>,
): WeatherThresholdPolicy {
  if (metric === "temperature") {
    return {
      ...policy,
      temperature: { ...policy.temperature, [direction]: series },
    };
  }
  return { ...policy, precipitation: { high: series } };
}

/** 城市未配置覆盖时，编辑器以默认值为起点（保存后才产生覆盖）。 */
function mergePolicy(
  defaults: WeatherThresholdPolicy,
  override: WeatherThresholdPolicy | undefined,
): WeatherThresholdPolicy {
  if (!override) return defaults;
  return {
    temperature: {
      high: { ...defaults.temperature.high, ...override.temperature.high },
      low: { ...defaults.temperature.low, ...override.temperature.low },
    },
    precipitation: { high: { ...defaults.precipitation.high, ...override.precipitation.high } },
  };
}

interface WeatherRulesEditFormProps {
  initialRules: WeatherRulesView;
  /** 已注册城市（含静态配置回退），作为覆盖对象。 */
  cities: string[];
  onSave: (rules: WeatherRulesUpdateRequest) => Promise<void>;
  onCancel: () => void;
  isUpdating: boolean;
  updateError: Error | null;
}

export function WeatherRulesEditForm({
  initialRules,
  cities,
  onSave,
  onCancel,
  isUpdating,
  updateError,
}: WeatherRulesEditFormProps) {
  const { t } = useI18n();
  const [defaults, setDefaults] = useState<WeatherThresholdPolicy>(initialRules.defaults);
  const [overrides, setOverrides] = useState<Record<string, WeatherThresholdPolicy>>(
    initialRules.cities ?? {},
  );
  const [selected, setSelected] = useState<string>(DEFAULT_CITY);
  const [formError, setFormError] = useState<string | null>(null);

  const isDefault = selected === DEFAULT_CITY;
  const currentPolicy = useMemo(
    () => (isDefault ? defaults : mergePolicy(defaults, overrides[selected])),
    [isDefault, defaults, overrides, selected],
  );

  const applyPolicy = useCallback(
    (next: WeatherThresholdPolicy) => {
      if (isDefault) {
        setDefaults(next);
      } else {
        setOverrides((prev) => ({ ...prev, [selected]: next }));
      }
    },
    [isDefault, selected],
  );

  const handleValueChange = useCallback(
    (section: Section, severity: string, value: number) => {
      const series = { ...seriesOf(currentPolicy, section.metric, section.direction) };
      series[severity] = value;
      setFormError(null);
      applyPolicy(withSeries(currentPolicy, section.metric, section.direction, series));
    },
    [applyPolicy, currentPolicy],
  );

  const handleResetDefault = useCallback(() => {
    setFormError(null);
    if (isDefault) {
      setDefaults(DEFAULT_POLICY);
    } else {
      setOverrides((prev) => {
        const next = { ...prev };
        delete next[selected];
        return next;
      });
    }
  }, [isDefault, selected]);

  const clearCityOverride = useCallback(() => {
    setOverrides((prev) => {
      const next = { ...prev };
      delete next[selected];
      return next;
    });
  }, [selected]);

  const sectionIssue = (section: Section): string | null => {
    if (section.metric === "precipitation") {
      return isPrecipitationValid(currentPolicy.precipitation.high)
        ? null
        : t("weather.rules.validation.precipitationNegative");
    }
    const series = seriesOf(currentPolicy, "temperature", section.direction);
    if (section.direction === "high") {
      return isHighMonotonic(series) ? null : t("weather.rules.validation.highMonotonic");
    }
    return isLowMonotonic(series) ? null : t("weather.rules.validation.lowMonotonic");
  };

  const validate = useCallback((): { scope: string; message: string } | null => {
    const scopes: Array<[string, WeatherThresholdPolicy]> = [
      [DEFAULT_CITY, defaults],
      ...Object.entries(overrides).map(
        ([city, override]): [string, WeatherThresholdPolicy] => [city, mergePolicy(defaults, override)],
      ),
    ];
    for (const [scope, policy] of scopes) {
      if (!isHighMonotonic(policy.temperature.high)) {
        return { scope, message: t("weather.rules.validation.highMonotonic") };
      }
      if (!isLowMonotonic(policy.temperature.low)) {
        return { scope, message: t("weather.rules.validation.lowMonotonic") };
      }
      if (!isPrecipitationValid(policy.precipitation.high)) {
        return { scope, message: t("weather.rules.validation.precipitationNegative") };
      }
    }
    return null;
  }, [defaults, overrides, t]);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    const issue = validate();
    if (issue) {
      // 切到出问题的配置对象，让 section 下方的即时错误直接可见
      setSelected(issue.scope);
      const scopeLabel = issue.scope === DEFAULT_CITY ? t("weather.rules.cityDefault") : issue.scope;
      setFormError(
        t("weather.rules.validation.scoped", { scope: scopeLabel, message: issue.message }),
      );
      return;
    }
    setFormError(null);
    try {
      await onSave({ version: 2, defaults, cities: overrides });
    } catch {
      // 服务端错误由 updateError（hook）统一展示，这里不覆盖本地校验信息
    }
  };

  const cityOptions = cities.includes(selected) || isDefault ? cities : [...cities, selected];

  return (
    <form className="ingest-form" onSubmit={handleSave}>
      <div className="filter-row">
        <span className="filter-label">{t("weather.rules.cityLabel")}</span>
        <select
          className="filter-input"
          value={selected}
          onChange={(e) => {
            setFormError(null);
            setSelected(e.target.value);
          }}
        >
          <option value={DEFAULT_CITY}>{t("weather.rules.cityDefault")}</option>
          {cityOptions.map((city) => (
            <option key={city} value={city}>{city}</option>
          ))}
        </select>
        {!isDefault && (
          <>
            <span className="detail-caption">{t("weather.rules.cityOverrideHint")}</span>
            {overrides[selected] && (
              <button type="button" className="button button-quiet button-small" onClick={clearCityOverride}>
                {t("weather.rules.clearCityOverride")}
              </button>
            )}
          </>
        )}
      </div>

      {SECTIONS.map((section) => {
        const issue = sectionIssue(section);
        return (
          <div key={section.key} style={{ marginTop: 16 }}>
            <h3 style={{ margin: "0 0 8px 0", fontSize: "14px" }}>{t(section.titleKey)}</h3>
            {CONFIGURABLE_SEVERITIES.map((severity) => {
              const series = seriesOf(currentPolicy, section.metric, section.direction);
              const value = series[severity];
              const numeric = typeof value === "number" && Number.isFinite(value) ? value : "";
              return (
                <div className="threshold-row" key={`${section.key}-${severity}`}>
                  <span className="severity-badge">{severityLabel(t, severity)}</span>
                  <input
                    className="threshold-slider"
                    type="range"
                    min={section.min}
                    max={section.max}
                    step={section.step}
                    value={numeric === "" ? section.min : numeric}
                    onChange={(e) => handleValueChange(section, severity, Number(e.target.value))}
                    aria-label={`${severityLabel(t, severity)} ${t(section.titleKey)}`}
                  />
                  <input
                    className="filter-input threshold-number"
                    type="number"
                    step={section.step}
                    value={numeric}
                    onChange={(e) => {
                      const next = Number(e.target.value);
                      handleValueChange(section, severity, Number.isFinite(next) ? next : 0);
                    }}
                    aria-label={`${severityLabel(t, severity)} ${section.unit}`}
                  />
                  <span className="detail-caption">{section.unit}</span>
                </div>
              );
            })}
            {issue !== null && (
              <span className="error-inline" role="alert">{issue}</span>
            )}
          </div>
        );
      })}

      <div className="threshold-row" style={{ marginTop: 16 }}>
        <span className="severity-badge">{severityLabel(t, "INFO")}</span>
        <span className="detail-caption">{t("weather.rules.infoAuto")}</span>
      </div>

      <div style={{ marginTop: 16 }}>
        <h3 style={{ margin: "0 0 8px 0", fontSize: "14px" }}>{t("weather.rules.bandTitle")}</h3>
        <ThresholdBandChart policy={currentPolicy} />
      </div>

      {formError !== null && (
        <span className="error-inline" role="alert">{formError}</span>
      )}
      <div className="ingest-actions">
        <button type="button" className="button button-quiet" onClick={handleResetDefault}>
          {isDefault ? t("weather.rules.resetDefault") : t("weather.rules.clearCityOverride")}
        </button>
        <button type="submit" className="button button-primary" disabled={isUpdating}>
          {isUpdating ? t("weather.rules.saving") : t("weather.rules.save")}
        </button>
        <button type="button" className="button button-quiet" onClick={onCancel}>
          {t("weather.rules.cancel")}
        </button>
      </div>
      {updateError && (
        <div className="error-inline" role="alert">
          {describeApiError(updateError, t, "errors.weatherSave")}
        </div>
      )}
    </form>
  );
}
