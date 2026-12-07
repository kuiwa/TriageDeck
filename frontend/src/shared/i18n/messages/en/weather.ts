import { weather as zhWeather } from "../zh/weather";

type WeatherKey = keyof typeof zhWeather;

export const weather: { [K in WeatherKey]: string } = {
  "weather.title": "Weather management",
  "weather.description":
    "Configure weather alert thresholds and trigger collection manually. Saved thresholds take effect immediately without a backend restart.",

  "weather.rules.title": "Weather thresholds",
  "weather.rules.caption":
    "An observation at or above a threshold triggers the matching severity; below every threshold is INFO.",
  "weather.rules.loadingPermissions": "Loading permissions…",
  "weather.rules.noPermission":
    "This account lacks weather:configure permission and cannot view or edit weather thresholds.",
  "weather.rules.notLoggedIn": "Not signed in or session expired. Please sign in again.",
  "weather.rules.loading": "Loading…",
  "weather.rules.loadFailed": "Failed to load: {message}",
  "weather.rules.edit": "Edit thresholds",
  "weather.rules.saving": "Saving…",
  "weather.rules.saved": "Thresholds saved and applied immediately; no restart needed",
  "weather.rules.saveFailed": "Save failed",
  "weather.rules.temperatureHeading": "Temperature thresholds (°C)",
  "weather.rules.precipitationHeading": "Precipitation thresholds (mm)",
  "weather.rules.thresholdPlaceholder": "Threshold",
  "weather.rules.resetDefault": "Reset to defaults",
  "weather.rules.save": "Save thresholds",
  "weather.rules.cancel": "Cancel",
  "weather.rules.value": "Temp ≥ {value}°C",
  "weather.rules.valuePrecip": "· Precip ≥ {value}mm",

  "weather.collect.title": "Manual weather collection",
  "weather.collect.caption":
    "Run one Open-Meteo collection for every registered city and publish it to Kafka. Weather alerts are then evaluated against the rules and persisted.",
  "weather.collect.loadingPermissionsTitle": "Loading permissions…",
  "weather.collect.noPermissionTitle": "Missing weather:configure permission",
  "weather.collect.button": "Collect all cities now",
  "weather.collect.collecting": "Collecting…",
  "weather.collect.loadingPermissions": "Loading permissions…",
  "weather.collect.noPermission":
    "This account lacks weather:configure permission and cannot trigger collection.",
  "weather.collect.noLocations": "No registered cities",
  "weather.collect.result": "Triggered {count} cities: {succeeded} succeeded, {failed} failed",
  "weather.collect.failure": "{location}: {reason}",
  "weather.collect.failed": "Failed to trigger collection",
};
