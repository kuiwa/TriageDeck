import React, { useCallback, useMemo, useState } from "react";
import type { WeatherRulesUpdateRequest, WeatherRulesView } from "../../../shared/api/types";
import { WeatherRulesView as RulesDisplay } from "./WeatherRulesView";
import { WeatherRulesEditForm } from "./WeatherRulesEditForm";
import { useWeatherRules } from "../hooks/useWeatherRules";
import { useWeatherLocations } from "../hooks/useWeatherLocations";
import { useI18n, type MessageKey } from "../../../shared/i18n";
import { describeApiError } from "../../../shared/i18n/errors";

const EMPTY_POLICY: WeatherRulesView = {
  version: 2,
  defaults: {
    temperature: { high: {}, low: {} },
    precipitation: { high: {} },
  },
  cities: {},
  effective: {},
};

export function WeatherRulesPanel({
  accessToken,
  canConfigure,
  permissionsLoading,
}: {
  accessToken: string | null;
  canConfigure: boolean;
  permissionsLoading: boolean;
}) {
  const { t } = useI18n();
  const [editMode, setEditMode] = useState(false);
  const [saveMessage, setSaveMessage] = useState<MessageKey | null>(null);

  const { rules, isLoading, isError, error, updateRules, isUpdating, updateError, refetch } =
    useWeatherRules(accessToken, canConfigure);
  const { locations } = useWeatherLocations(canConfigure);

  const cities = useMemo(() => locations.map((entry) => entry.location), [locations]);

  const handleEdit = useCallback(() => {
    setEditMode(true);
    setSaveMessage(null);
  }, []);

  const handleCancel = useCallback(() => {
    setEditMode(false);
    setSaveMessage(null);
  }, []);

  const handleSave = async (nextRules: WeatherRulesUpdateRequest) => {
    setSaveMessage(null);
    await updateRules(nextRules);
    setSaveMessage("weather.rules.saved");
    setEditMode(false);
    void refetch();
  };

  if (permissionsLoading) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">{t("weather.rules.title")}</h2>
        <p className="detail-caption">{t("weather.rules.loadingPermissions")}</p>
      </section>
    );
  }

  if (!canConfigure) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">{t("weather.rules.title")}</h2>
        <p className="detail-caption" role="note">
          {accessToken ? t("weather.rules.noPermission") : t("weather.rules.notLoggedIn")}
        </p>
      </section>
    );
  }

  if (isLoading) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">{t("weather.rules.title")}</h2>
        <p className="detail-caption">{t("weather.rules.loading")}</p>
      </section>
    );
  }

  if (isError) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">{t("weather.rules.title")}</h2>
        <div className="error-inline" role="alert">
          {t("weather.rules.loadFailed", { message: describeApiError(error, t, "errors.weatherRules") })}
        </div>
      </section>
    );
  }

  const currentRules = rules ?? EMPTY_POLICY;

  return (
    <section className="alert-card" aria-labelledby="weather-rules-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-rules-title">{t("weather.rules.title")}</h2>
          <p className="section-caption">{t("weather.rules.caption")}</p>
        </div>
        <button
          type="button"
          className="button button-primary"
          onClick={handleEdit}
          disabled={isUpdating}
        >
          {isUpdating ? t("weather.rules.saving") : t("weather.rules.edit")}
        </button>
      </div>

      {editMode ? (
        <WeatherRulesEditForm
          initialRules={currentRules}
          cities={cities}
          isUpdating={isUpdating}
          updateError={updateError}
          onSave={handleSave}
          onCancel={handleCancel}
        />
      ) : (
        <RulesDisplay rules={currentRules} />
      )}

      {saveMessage && <div className="detail-caption" style={{ marginTop: 12 }}>{t(saveMessage)}</div>}
    </section>
  );
}
