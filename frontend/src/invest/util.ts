export function fmtNum(value: number | null | undefined, digits = 2): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "--";
  return value.toLocaleString("zh-CN", { minimumFractionDigits: digits, maximumFractionDigits: digits });
}

export function fmtPct(value: number | null | undefined): string {
  if (value === null || value === undefined || Number.isNaN(value)) return "--";
  const sign = value > 0 ? "+" : "";
  return `${sign}${value.toFixed(2)}%`;
}

export function fmtTime(value: string | null | undefined): string {
  if (!value) return "--";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("zh-CN", { hour12: false });
}

export function fmtDate(value: string | null | undefined): string {
  if (!value) return "--";
  return value.slice(0, 10);
}

export function toneClass(value: number): string {
  if (value > 0) return "inv-up";
  if (value < 0) return "inv-down";
  return "inv-flat";
}

export function safeParseJson(text: string | null | undefined): unknown {
  if (!text) return null;
  try {
    return JSON.parse(text) as unknown;
  } catch {
    return null;
  }
}

export function prettyJson(text: string | null | undefined): string {
  const parsed = safeParseJson(text);
  if (parsed === null) return text ?? "";
  return JSON.stringify(parsed, null, 2);
}

export function asRecord(value: unknown): Record<string, unknown> {
  if (value && typeof value === "object" && !Array.isArray(value)) {
    return value as Record<string, unknown>;
  }
  return {};
}

export function asArray(value: unknown): unknown[] {
  return Array.isArray(value) ? value : [];
}

export function textOf(record: Record<string, unknown>, key: string, fallback = ""): string {
  const value = record[key];
  return typeof value === "string" ? value : fallback;
}

export function actionLabel(action: string): string {
  switch (action) {
    case "BUY": return "买入";
    case "SELL": return "卖出";
    case "HOLD": return "持有";
    case "WATCH": return "观察";
    case "AVOID": return "回避";
    default: return action;
  }
}

export function instrumentTypeLabel(type: string, name: string, symbol = ""): string {
  if (type === "INDEX") return "指数";
  if (symbol.toLowerCase().startsWith("hk")) return "港股";
  return name.toUpperCase().includes("ETF") ? "ETF" : "个股";
}

export function ruleLabel(ruleType: string): string {
  switch (ruleType) {
    case "DAILY_CHANGE_PCT": return "日涨跌幅 ±%";
    case "PRICE_ABOVE": return "价格上破";
    case "PRICE_BELOW": return "价格下破";
    case "PROFIT_PCT_ABOVE": return "止盈（盈利%）";
    case "PROFIT_PCT_BELOW": return "止损（亏损%）";
    default: return ruleType;
  }
}

export function sideLabel(side: string): string {
  switch (side) {
    case "BUY": return "买入";
    case "SELL": return "卖出";
    case "ADJUST": return "调整";
    case "DIVIDEND": return "分红";
    default: return side;
  }
}

export const DISCLAIMER = "AI 辅助分析，不构成投资建议，投资决策由本人负责。";
