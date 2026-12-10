import { errors as zhErrors } from "../zh/errors";

type ErrorsKey = keyof typeof zhErrors;

export const errors: { [K in ErrorsKey]: string } = {
  "errors.UNAUTHORIZED": "Not authenticated or credentials have expired. Please sign in again.",
  "errors.ACCESS_DENIED": "You do not have permission to perform this action.",
  "errors.ALREADY_CLEARED": "This alert has already been cleared.",
  "errors.ALERT_NOT_FOUND": "Alert not found.",
  "errors.VALIDATION_FAILED": "Invalid request parameters.",
  "errors.EXPORT_TOO_LARGE":
    "The export exceeds the row limit; narrow the time range or add filters and retry.",
  "errors.AI_UNAVAILABLE": "The AI service is temporarily unavailable. Please retry later.",
  "errors.AI_UNPARSEABLE": "Could not parse the question; please rephrase it.",
  "errors.RATE_LIMITED": "Too many requests; please retry later.",
  "errors.NO_TOKEN": "Not signed in or session expired. Please sign in again.",
  "errors.NO_ALERT_ID": "Missing alert ID.",
  "errors.UNKNOWN": "Something went wrong. Please retry later.",
  "errors.fetchAlerts": "Failed to load active alerts.",
  "errors.fetchHistory": "Failed to load alert history.",
  "errors.fetchDetail": "Failed to load alert details.",
  "errors.clearAlert": "Failed to clear the alert.",
  "errors.ingestAlert": "Failed to report the alert.",
  "errors.auditQuery": "Failed to load audit events.",
  "errors.auditExport": "Failed to export audit events.",
  "errors.aiQuery": "AI query failed.",
  "errors.briefing": "Failed to generate the AI briefing.",
  "errors.weatherRules": "Failed to load weather thresholds.",
  "errors.weatherSave": "Failed to save weather thresholds.",
  "errors.weatherCollect": "Failed to trigger weather collection.",
  "errors.weatherLocations": "Failed to load or modify cities.",
  "errors.weatherObservations": "Failed to load the weather observation curve.",
  "errors.guestbookPost": "Failed to submit the message.",
  "errors.guestbookList": "Failed to load messages.",
};

