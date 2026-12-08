import { SEVERITY_ORDER, type Severity } from "./severity";
import type { WeatherThresholdPolicy } from "./api/types";

/** 温度滑块的可视范围（同时用于色带图）。 */
export const TEMPERATURE_MIN = -50;
export const TEMPERATURE_MAX = 60;
/** 降水滑块上限。 */
export const PRECIPITATION_MAX = 200;

function asNumberMap(series: Record<string, number> | undefined): Record<string, number> {
  return series ?? {};
}

function seriesValue(series: Record<string, number>, severity: Severity): number | null {
  const value = series[severity];
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

/** 单方向分类：高温取 >=，低温取 <=，取最严重的命中级别。 */
export function classifySeries(
  value: number | null,
  series: Record<string, number>,
  direction: "high" | "low",
): Severity | null {
  if (value === null || !Number.isFinite(value)) return null;
  let matched: Severity | null = null;
  for (const severity of [...SEVERITY_ORDER].reverse()) {
    const threshold = seriesValue(series, severity);
    if (threshold === null) continue;
    const hit = direction === "high" ? value >= threshold : value <= threshold;
    if (hit) {
      matched = severity;
      break;
    }
  }
  return matched;
}

function moreSevere(a: Severity | null, b: Severity | null): Severity | null {
  if (!a) return b;
  if (!b) return a;
  return SEVERITY_ORDER.indexOf(a) <= SEVERITY_ORDER.indexOf(b) ? a : b;
}

/** 与后端一致的温度综合等级：高温与低温取较严重者，都不命中为 null（INFO）。 */
export function temperatureSeverity(
  value: number | null,
  policy: WeatherThresholdPolicy,
): Severity | null {
  return moreSevere(
    classifySeries(value, asNumberMap(policy.temperature.high), "high"),
    classifySeries(value, asNumberMap(policy.temperature.low), "low"),
  );
}

export function precipitationSeverity(
  value: number | null,
  policy: WeatherThresholdPolicy,
): Severity | null {
  return classifySeries(value, asNumberMap(policy.precipitation.high), "high");
}

/** 高温序列必须单调不减。 */
export function isHighMonotonic(series: Record<string, number>): boolean {
  let previous: number | null = null;
  for (const severity of SEVERITY_ORDER) {
    const value = seriesValue(series, severity);
    if (value === null) continue;
    if (previous !== null && value < previous) return false;
    previous = value;
  }
  return true;
}

/** 低温序列必须单调不增（级别越高门限越低）。 */
export function isLowMonotonic(series: Record<string, number>): boolean {
  let previous: number | null = null;
  for (const severity of SEVERITY_ORDER) {
    const value = seriesValue(series, severity);
    if (value === null) continue;
    if (previous !== null && value > previous) return false;
    previous = value;
  }
  return true;
}

export function isPrecipitationValid(series: Record<string, number>): boolean {
  return SEVERITY_ORDER.every((severity) => {
    const value = seriesValue(series, severity);
    return value === null || value >= 0;
  });
}
