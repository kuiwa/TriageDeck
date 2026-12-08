import { useMemo } from "react";
import type {
  WeatherObservationSeries,
  WeatherThresholdPolicy,
} from "../../../shared/api/types";
import { SEVERITY_ORDER, severityClass } from "../../../shared/severity";
import { useI18n } from "../../../shared/i18n";
import { formatLocalDateTime } from "../../../shared/datetime";

interface TemperatureChartProps {
  series: WeatherObservationSeries | undefined;
  policy: WeatherThresholdPolicy | null;
  isLoading?: boolean;
}

const WIDTH = 640;
const HEIGHT = 220;
const PADDING = { top: 16, right: 12, bottom: 28, left: 40 };

interface ReferenceLine {
  value: number;
  severity: string;
  direction: "high" | "low";
}

function collectReferenceLines(policy: WeatherThresholdPolicy | null): ReferenceLine[] {
  if (!policy) return [];
  const lines: ReferenceLine[] = [];
  for (const severity of SEVERITY_ORDER) {
    const high = policy.temperature.high[severity];
    const low = policy.temperature.low[severity];
    if (typeof high === "number" && Number.isFinite(high)) {
      lines.push({ value: high, severity, direction: "high" });
    }
    if (typeof low === "number" && Number.isFinite(low)) {
      lines.push({ value: low, severity, direction: "low" });
    }
  }
  return lines;
}

/**
 * 当天温度曲线（纯 SVG，无图表库依赖）：
 * 横轴为采集时间，纵轴为温度，虚线为各等级高/低温门限。
 */
export function TemperatureChart({ series, policy, isLoading = false }: TemperatureChartProps) {
  const { t } = useI18n();
  const points = useMemo(
    () => (series?.points ?? []).filter(
      (point): point is typeof point & { temperatureC: number } =>
        typeof point.temperatureC === "number" && Number.isFinite(point.temperatureC),
    ),
    [series],
  );
  const references = useMemo(() => collectReferenceLines(policy), [policy]);

  const chart = useMemo(() => {
    if (points.length === 0) return null;
    const times = points.map((point) => new Date(point.observedAt).getTime());
    const minTime = Math.min(...times);
    const maxTime = Math.max(...times);
    const temperatures = points.map((point) => point.temperatureC);
    let minTemp = Math.min(...temperatures);
    let maxTemp = Math.max(...temperatures);
    for (const line of references) {
      minTemp = Math.min(minTemp, line.value);
      maxTemp = Math.max(maxTemp, line.value);
    }
    const padding = Math.max(1, (maxTemp - minTemp) * 0.12);
    minTemp -= padding;
    maxTemp += padding;
    const innerWidth = WIDTH - PADDING.left - PADDING.right;
    const innerHeight = HEIGHT - PADDING.top - PADDING.bottom;
    const x = (time: number) =>
      PADDING.left + (maxTime === minTime ? innerWidth / 2 : ((time - minTime) / (maxTime - minTime)) * innerWidth);
    const y = (temp: number) =>
      PADDING.top + innerHeight - ((temp - minTemp) / (maxTemp - minTemp)) * innerHeight;
    return { x, y, minTemp, maxTemp, minTime, maxTime };
  }, [points, references]);

  if (isLoading) {
    return <p className="detail-caption">{t("weather.chart.loading")}</p>;
  }
  if (!chart || points.length === 0) {
    return <p className="detail-caption">{t("weather.chart.empty")}</p>;
  }

  const path = points
    .map((point, index) => {
      const px = chart.x(new Date(point.observedAt).getTime());
      const py = chart.y(point.temperatureC);
      return `${index === 0 ? "M" : "L"}${px.toFixed(1)},${py.toFixed(1)}`;
    })
    .join(" ");

  return (
    <figure className="temperature-chart">
      <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} role="img" aria-label={t("weather.chart.aria")}>
        <rect
          x={PADDING.left}
          y={PADDING.top}
          width={WIDTH - PADDING.left - PADDING.right}
          height={HEIGHT - PADDING.top - PADDING.bottom}
          className="temperature-chart-plot"
        />
        {references.map((line) => (
          <g key={`${line.direction}-${line.severity}-${line.value}`}>
            <line
              x1={PADDING.left}
              x2={WIDTH - PADDING.right}
              y1={chart.y(line.value)}
              y2={chart.y(line.value)}
              className={`temperature-chart-threshold severity-${line.severity.toLowerCase()}`}
            />
            <text
              x={WIDTH - PADDING.right - 2}
              y={chart.y(line.value) - 3}
              textAnchor="end"
              className="temperature-chart-label"
            >
              {line.direction === "low" ? "≤" : "≥"}{line.value}
            </text>
          </g>
        ))}
        <path d={path} className="temperature-chart-line" />
        {points.map((point) => (
          <circle
            key={`${point.observedAt}-${point.temperatureC}`}
            cx={chart.x(new Date(point.observedAt).getTime())}
            cy={chart.y(point.temperatureC)}
            r={2.5}
            className={`temperature-chart-dot ${severityClass(point.severity)}`}
          />
        ))}
        <text x={PADDING.left} y={HEIGHT - 8} className="temperature-chart-label">
          {formatLocalDateTime(series?.points[0]?.observedAt ?? null)}
        </text>
        <text x={WIDTH - PADDING.right} y={HEIGHT - 8} textAnchor="end" className="temperature-chart-label">
          {formatLocalDateTime(series?.points[series.points.length - 1]?.observedAt ?? null)}
        </text>
        <text x={PADDING.left - 6} y={PADDING.top + 8} textAnchor="end" className="temperature-chart-label">
          {Math.round(chart.maxTemp)}°C
        </text>
        <text
          x={PADDING.left - 6}
          y={HEIGHT - PADDING.bottom}
          textAnchor="end"
          className="temperature-chart-label"
        >
          {Math.round(chart.minTemp)}°C
        </text>
      </svg>
      <figcaption className="detail-caption">{t("weather.chart.caption")}</figcaption>
    </figure>
  );
}
