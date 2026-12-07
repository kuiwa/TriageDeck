import React, { useCallback, useState } from "react";
import type { WeatherRulesView } from "../../../shared/api/types";
import { WeatherRulesView as RulesDisplay } from "./WeatherRulesView";
import { WeatherRulesEditForm } from "./WeatherRulesEditForm";
import { useWeatherRules } from "../hooks/useWeatherRules";

export function WeatherRulesPanel() {
  const [editMode, setEditMode] = useState(false);
  const [saveMessage, setSaveMessage] = useState<string | null>(null);

  const { rules, isLoading, isError, error, updateRules, isUpdating, updateError, refetch } =
    useWeatherRules(null);

  const handleEdit = useCallback(() => {
    setEditMode(true);
    setSaveMessage(null);
  }, []);

  const handleCancel = useCallback(() => {
    setEditMode(false);
    setSaveMessage(null);
  }, []);

  const handleSave = async (nextRules: WeatherRulesView) => {
    setSaveMessage(null);
    try {
      await updateRules(nextRules);
      setSaveMessage("门限已保存并立即生效，无需重启");
      setEditMode(false);
      void refetch();
    } catch (err) {
      throw err;
    }
  };

  if (isLoading) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">天气门限配置</h2>
        <p className="detail-caption">正在加载…</p>
      </section>
    );
  }

  if (isError) {
    return (
      <section className="alert-card" aria-labelledby="weather-rules-title">
        <h2 className="section-title" id="weather-rules-title">天气门限配置</h2>
        <div className="error-inline" role="alert">加载失败：{error?.message}</div>
      </section>
    );
  }

  const currentRules = rules ?? {
    temperatureC: {},
    precipitationMm: {},
  };

  return (
    <section className="alert-card" aria-labelledby="weather-rules-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-rules-title">天气门限配置</h2>
          <p className="section-caption">
            观测值 ≥ 门限时触发对应等级，未达任何门限则为 INFO。
          </p>
        </div>
        <button
          type="button"
          className="button button-primary"
          onClick={handleEdit}
          disabled={isUpdating}
        >
          {isUpdating ? "保存中…" : "编辑门限"}
        </button>
      </div>

      {editMode ? (
        <WeatherRulesEditForm
          initialRules={currentRules}
          isUpdating={isUpdating}
          updateError={updateError}
          onSave={handleSave}
          onCancel={handleCancel}
        />
      ) : (
        <RulesDisplay rules={currentRules} />
      )}

      {saveMessage && <div className="detail-caption" style={{ marginTop: 12 }}>{saveMessage}</div>}
    </section>
  );
}