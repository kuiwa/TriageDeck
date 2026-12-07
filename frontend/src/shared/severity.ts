/**
 * 严重级别展示辅助（枚举与顺序见 docs/02b-contract.md §1.1）。
 * 表格徽标、顶部计数看板共用，避免各写一份映射。
 */

import type { MessageKey, Translate } from "./i18n";

export const SEVERITY_ORDER = ["CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"] as const;

export type Severity = (typeof SEVERITY_ORDER)[number];

/** 级别 → 文案 key，避免组件里拼字符串后做类型断言。 */
export const SEVERITY_MESSAGE_KEYS: Record<Severity, MessageKey> = {
  CRITICAL: "severity.CRITICAL",
  HIGH: "severity.HIGH",
  MEDIUM: "severity.MEDIUM",
  LOW: "severity.LOW",
  INFO: "severity.INFO",
};

export function severityLabel(t: Translate, severity: Severity): string {
  return t(SEVERITY_MESSAGE_KEYS[severity]);
}

/** 表格徽标样式类；未知值退化为默认样式。 */
export function severityClass(severity: string): string {
  switch (severity) {
    case "CRITICAL": return "severity-critical";
    case "HIGH": return "severity-high";
    case "MEDIUM": return "severity-medium";
    case "LOW": return "severity-low";
    case "INFO": return "severity-info";
    default: return "severity-default";
  }
}
