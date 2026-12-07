import { severity as zhSeverity } from "../zh/severity";

type SeverityKey = keyof typeof zhSeverity;

export const severity: { [K in SeverityKey]: string } = {
  "severity.CRITICAL": "Critical",
  "severity.HIGH": "High",
  "severity.MEDIUM": "Medium",
  "severity.LOW": "Low",
  "severity.INFO": "Info",
};
