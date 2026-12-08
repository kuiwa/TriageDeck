import type { WeatherRulesView as Rules } from "../../../shared/api/types";
import { SEVERITY_ORDER, severityLabel } from "../../../shared/severity";
import { useI18n } from "../../../shared/i18n";
import { ThresholdBandChart } from "./ThresholdBandChart";

interface WeatherRulesViewProps {
  rules: Rules;
}

function formatThreshold(value: number | undefined): string {
  return typeof value === "number" && Number.isFinite(value) ? String(value) : "—";
}

/** 门限只读展示：默认值表格 + 城市覆盖清单 + 温度色带。 */
export function WeatherRulesView({ rules }: WeatherRulesViewProps) {
  const { t } = useI18n();
  const cities = Object.keys(rules.cities ?? {});

  return (
    <div>
      <div className="table-scroll">
        <table className="alert-table">
          <caption className="sr-only">{t("weather.rules.title")}</caption>
          <thead>
            <tr>
              <th scope="col">{t("weather.rules.column.severity")}</th>
              <th scope="col">{t("weather.rules.column.temperatureHigh")}</th>
              <th scope="col">{t("weather.rules.column.temperatureLow")}</th>
              <th scope="col">{t("weather.rules.column.precipitation")}</th>
            </tr>
          </thead>
          <tbody>
            {SEVERITY_ORDER.map((severity) => (
              <tr key={severity}>
                <td>
                  <span className="severity-badge">{severityLabel(t, severity)}</span>
                </td>
                {severity === "INFO" ? (
                  <td className="detail-caption" colSpan={3}>
                    {t("weather.rules.infoAuto")}
                  </td>
                ) : (
                  <>
                    <td className="cell-mono">
                      {formatThreshold(rules.defaults.temperature.high[severity])} °C
                    </td>
                    <td className="cell-mono">
                      {formatThreshold(rules.defaults.temperature.low[severity])} °C
                    </td>
                    <td className="cell-mono">
                      {formatThreshold(rules.defaults.precipitation.high[severity])} mm
                    </td>
                  </>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div style={{ marginTop: 16 }}>
        <ThresholdBandChart policy={rules.defaults} />
      </div>

      <p className="detail-caption" style={{ marginTop: 12 }}>
        {cities.length === 0
          ? t("weather.rules.noCityOverrides")
          : t("weather.rules.cityOverrides", { cities: cities.join(", ") })}
      </p>
    </div>
  );
}
