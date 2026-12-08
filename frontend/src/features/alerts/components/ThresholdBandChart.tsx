import { useI18n } from "../../../shared/i18n";
import { SEVERITY_ORDER } from "../../../shared/severity";
import {
  TEMPERATURE_MAX,
  TEMPERATURE_MIN,
  temperatureSeverity,
} from "../../../shared/weatherThresholds";
import type { WeatherThresholdPolicy } from "../../../shared/api/types";

interface ThresholdBandChartProps {
  policy: WeatherThresholdPolicy;
}

interface Band {
  from: number;
  to: number;
  severity: string;
}

/** 把 [-50, 60] 按所有门限切段，逐段取中点计算生效等级，得到色带。 */
function buildBands(policy: WeatherThresholdPolicy): Band[] {
  const thresholds = new Set<number>([TEMPERATURE_MIN, TEMPERATURE_MAX]);
  for (const direction of ["high", "low"] as const) {
    for (const severity of SEVERITY_ORDER) {
      const value = policy.temperature[direction]?.[severity];
      if (typeof value === "number" && Number.isFinite(value)
          && value > TEMPERATURE_MIN && value < TEMPERATURE_MAX) {
        thresholds.add(value);
      }
    }
  }
  const points = [...thresholds].sort((a, b) => a - b);
  const bands: Band[] = [];
  for (let i = 0; i < points.length - 1; i += 1) {
    const from = points[i];
    const to = points[i + 1];
    const severity = temperatureSeverity((from + to) / 2, policy) ?? "INFO";
    bands.push({ from, to, severity });
  }
  return bands;
}

/**
 * 温度区间预览：横轴 -50..60°C，颜色表示当前配置下该温度会触发的等级。
 * 高温、低温双向区间同时展示，便于确认「>38 或 <5 都是 CRITICAL」这类配置。
 */
export function ThresholdBandChart({ policy }: ThresholdBandChartProps) {
  const { t } = useI18n();
  const bands = buildBands(policy);
  const span = TEMPERATURE_MAX - TEMPERATURE_MIN;
  const x = (value: number) => ((value - TEMPERATURE_MIN) / span) * 100;

  return (
    <figure className="threshold-band">
      <svg viewBox="0 0 100 14" role="img" aria-label={t("weather.rules.bandAria")}>
        {bands.map((band) => (
          <rect
            key={`${band.from}-${band.to}`}
            x={x(band.from)}
            y={0}
            width={Math.max(0, x(band.to) - x(band.from))}
            height={14}
            className={`band band-${band.severity.toLowerCase()}`}
          />
        ))}
      </svg>
      <div className="threshold-band-scale" aria-hidden="true">
        <span>{TEMPERATURE_MIN}°C</span>
        <span>0°C</span>
        <span>{TEMPERATURE_MAX}°C</span>
      </div>
      <figcaption className="detail-caption">{t("weather.rules.bandCaption")}</figcaption>
    </figure>
  );
}
