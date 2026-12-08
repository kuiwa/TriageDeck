import React, { useState } from "react";
import { useWeatherLocations } from "../hooks/useWeatherLocations";
import { useI18n } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";
import {
  cityPresetLabel,
  findCityPreset,
  WEATHER_CITY_PRESETS,
} from "../../../shared/weatherCities";

interface WeatherLocationsPanelProps {
  canConfigure: boolean;
  permissionsLoading: boolean;
}

function parseCoordinate(text: string): number | undefined {
  if (text.trim() === "") return undefined;
  const value = Number(text);
  return Number.isFinite(value) ? value : undefined;
}

/**
 * 城市增删。删除只停止后续采集，已有活动告警保留到次日零点由过期任务清理；
 * 重新添加后当天告警沿用原指纹继续更新（需求 8）。
 */
export function WeatherLocationsPanel({ canConfigure, permissionsLoading }: WeatherLocationsPanelProps) {
  const { t, locale } = useI18n();
  const {
    locations,
    persisted,
    isLoading,
    isError,
    error,
    addLocation,
    isAdding,
    addError,
    removeLocation,
    isRemoving,
    removeError,
  } = useWeatherLocations(canConfigure);

  const [location, setLocation] = useState("");
  const [latitude, setLatitude] = useState("");
  const [longitude, setLongitude] = useState("");
  const [presetId, setPresetId] = useState("");
  const [pendingRemove, setPendingRemove] = useState<string | null>(null);
  const [validationError, setValidationError] = useState<string | null>(null);

  const disabled = permissionsLoading || !canConfigure;

  const handlePresetChange = (id: string) => {
    setPresetId(id);
    setValidationError(null);
    const preset = findCityPreset(id);
    if (!preset) return;
    setLocation(preset.id);
    setLatitude(String(preset.latitude));
    setLongitude(String(preset.longitude));
  };

  const handleLocationChange = (value: string) => {
    setLocation(value);
    if (presetId !== "" && value !== presetId) setPresetId("");
  };

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    setValidationError(null);
    const name = location.trim();
    if (!name) {
      setValidationError(t("weather.locations.nameRequired"));
      return;
    }
    const lat = parseCoordinate(latitude);
    const lon = parseCoordinate(longitude);
    if ((lat === undefined) !== (lon === undefined)) {
      setValidationError(t("weather.locations.coordinatesPair"));
      return;
    }
    try {
      await addLocation({ location: name, latitude: lat, longitude: lon });
      setLocation("");
      setLatitude("");
      setLongitude("");
      setPresetId("");
    } catch {
      // addError 已由 hook 提供
    }
  };

  const handleRemove = async (city: string) => {
    try {
      await removeLocation(city);
      setPendingRemove(null);
    } catch {
      // removeError 已由 hook 提供
    }
  };

  if (permissionsLoading) {
    return (
      <section className="alert-card" aria-labelledby="weather-locations-title">
        <h2 className="section-title" id="weather-locations-title">{t("weather.locations.title")}</h2>
        <p className="detail-caption">{t("weather.locations.loadingPermissions")}</p>
      </section>
    );
  }

  if (!canConfigure) {
    return (
      <section className="alert-card" aria-labelledby="weather-locations-title">
        <h2 className="section-title" id="weather-locations-title">{t("weather.locations.title")}</h2>
        <p className="detail-caption" role="note">{t("weather.locations.noPermission")}</p>
      </section>
    );
  }

  return (
    <section className="alert-card" aria-labelledby="weather-locations-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-locations-title">{t("weather.locations.title")}</h2>
          <p className="section-caption">{t("weather.locations.caption")}</p>
        </div>
      </div>

      {isLoading ? (
        <p className="detail-caption">{t("weather.locations.loading")}</p>
      ) : isError ? (
        <div className="error-inline" role="alert">
          {t("weather.locations.loadFailed", {
            message: describeApiError(error, t, "errors.weatherLocations"),
          })}
        </div>
      ) : (
        <>
          {locations.length === 0 ? (
            <p className="detail-caption">{t("weather.locations.empty")}</p>
          ) : (
            <ul className="location-list">
              {locations.map((entry) => (
                <li key={entry.location} className="location-item">
                  <span className="cell-mono">{entry.location}</span>
                  <span className="detail-caption">
                    {entry.latitude != null && entry.longitude != null
                      ? `${entry.latitude}, ${entry.longitude}`
                      : t("weather.locations.defaultCoordinates")}
                  </span>
                  {pendingRemove === entry.location ? (
                    <span className="location-actions">
                      <button
                        type="button"
                        className="button button-danger button-small"
                        onClick={() => void handleRemove(entry.location)}
                        disabled={isRemoving}
                      >
                        {isRemoving ? t("weather.locations.removing") : t("weather.locations.confirmRemove")}
                      </button>
                      <button
                        type="button"
                        className="button button-quiet button-small"
                        onClick={() => setPendingRemove(null)}
                      >
                        {t("weather.locations.cancel")}
                      </button>
                    </span>
                  ) : (
                    <button
                      type="button"
                      className="button button-quiet button-small"
                      onClick={() => setPendingRemove(entry.location)}
                      disabled={disabled}
                    >
                      {t("weather.locations.remove")}
                    </button>
                  )}
                </li>
              ))}
            </ul>
          )}
          {!persisted && (
            <p className="detail-caption">{t("weather.locations.fallbackHint")}</p>
          )}
          <p className="detail-caption">{t("weather.locations.removeHint")}</p>
        </>
      )}

      <form className="ingest-form" onSubmit={handleAdd} style={{ marginTop: 12 }}>
        <div className="filter-row">
          <span className="filter-label">{t("weather.locations.presetLabel")}</span>
          <select
            className="filter-input"
            value={presetId}
            onChange={(e) => handlePresetChange(e.target.value)}
            disabled={disabled}
            aria-label={t("weather.locations.presetLabel")}
          >
            <option value="">{t("weather.locations.presetPlaceholder")}</option>
            {WEATHER_CITY_PRESETS.map((preset) => (
              <option key={preset.id} value={preset.id}>
                {cityPresetLabel(preset, locale)} · {preset.id}
              </option>
            ))}
          </select>
          <span className="filter-label">{t("weather.locations.nameLabel")}</span>
          <input
            className="filter-input"
            type="text"
            value={location}
            onChange={(e) => handleLocationChange(e.target.value)}
            placeholder={t("weather.locations.namePlaceholder")}
            disabled={disabled}
          />
          <span className="filter-label">{t("weather.locations.latitude")}</span>
          <input
            className="filter-input"
            type="number"
            step="0.0001"
            value={latitude}
            onChange={(e) => setLatitude(e.target.value)}
            placeholder="30.5728"
            disabled={disabled}
          />
          <span className="filter-label">{t("weather.locations.longitude")}</span>
          <input
            className="filter-input"
            type="number"
            step="0.0001"
            value={longitude}
            onChange={(e) => setLongitude(e.target.value)}
            placeholder="104.0668"
            disabled={disabled}
          />
          <button type="submit" className="button button-primary button-small" disabled={disabled || isAdding}>
            {isAdding ? t("weather.locations.adding") : t("weather.locations.add")}
          </button>
        </div>
        <p className="detail-caption">{t("weather.locations.presetHint")}</p>
        {validationError && <span className="error-inline" role="alert">{validationError}</span>}
        {addError !== null && (
          <span className="error-inline" role="alert">
            {describeApiError(addError, t, "errors.weatherLocations")}
          </span>
        )}
        {removeError !== null && (
          <span className="error-inline" role="alert">
            {describeApiError(removeError, t, "errors.weatherLocations")}
          </span>
        )}
      </form>
    </section>
  );
}
