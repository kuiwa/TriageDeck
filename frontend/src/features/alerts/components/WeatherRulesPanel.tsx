import React, { useCallback, useState } from "react";
import type { WeatherRulesView } from "../../../shared/api/types";
import { SEVERITY_ORDER, SEVERITY_LABELS } from "../../../shared/severity";
import { useWeatherRules } from "../hooks/useWeatherRules";

const DEFAULT_RULES: WeatherRulesView = {
  temperatureC: { LOW: 30, MEDIUM: 35, HIGH: 38, CRITICAL: 40 },
  precipitationMm: { LOW: 5, MEDIUM: 10, HIGH: 20, CRITICAL: 50 },
};

function parseValue(text: string): number | null {
  const n = Number(text);
  return Number.isFinite(n) ? n : null;
}

export function WeatherRulesPanel() {
  const [editMode, setEditMode] = useState(false);
  const [form, setForm] = useState<WeatherRulesView>(DEFAULT_RULES);
  const [formError, setFormError] = useState<string | null>(null);
  const [saveMessage, setSaveMessage] = useState<string | null>(null);

  const { rules, isLoading, isError, error, updateRules, isUpdating, updateError, refetch } =
    useWeatherRules(null);

  const currentRules = rules ?? form;

  const handleEdit = useCallback(() => {
    setForm(rules ?? DEFAULT_RULES);
    setEditMode(true);
  }, [rules]);

  const handleCancel = useCallback(() => {
    setEditMode(false);
    setForm(rules ?? DEFAULT_RULES);
  }, [rules]);

  const handleChange = useCallback(
    (metric: keyof WeatherRulesView, severity: (typeof SEVERITY_ORDER)[number], e: React.ChangeEvent<HTMLInputElement>) => {
      setForm((prev) => ({ ...prev, [metric]: { ...prev[metric], [severity]: parseValue(e.target.value) ?? 0 } }));
    },
    []
  );

  const handleResetDefault = useCallback(() => {
    setForm(DEFAULT_RULES);
    setFormError(null);
    setSaveMessage(null);
  }, []);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    setSaveMessage(null);
    try {
      await updateRules(form);
      setSaveMessage("门限已保存并立即生效，无需重启");
      setEditMode(false);
      void refetch();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : "保存失败");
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

  return (
    <section className="alert-card" aria-labelledby="weather-rules-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-rules-title">天气门限配置</h2>
          <p className="section-caption">
            观测值 ≥ 门限时触发对应等级，未达任何门限则为 INFO。
          </p>
        </div>
        <button type="button" className="button button-primary" onClick={handleEdit} disabled={isUpdating}>
          {isUpdating ? "保存中…" : "编辑门限"}
        </button>
      </div>
      {editMode ? (
        <EditView />
      ) : (
        <ViewView rules={currentRules} />
      )}
      {saveMessage && <div className="detail-caption" style={{ marginTop: 12 }}>{saveMessage}</div>}
      {updateError && <div className="error-inline" role="alert">{updateError.message}</div>}
    </section>
  );
}

function ViewView({ rules }: { rules: WeatherRulesView }) {
  return (
    <div className="weather-rules-grid">
      {SEVERITY_ORDER.map((s) => (
        <div key={s} className="weather-rule-row">
          <span className="weather-rule-label">{SEVERITY_LABELS[s]} ({s})</span>
          <div className="weather-rule-metrics">
            <span>气温 ≥ {rules.temperatureC[s] ?? "—"}°C</span>
            <span>· 降水 ≥ {rules.precipitationMm[s] ?? "—"}mm</span>
          </div>
        </div>
      ))}
    </div>
  );
}

function EditView() {
  const { rules, refetch } = useWeatherRules(null);
  const [form, setForm] = useState<WeatherRulesView>(rules ?? DEFAULT_RULES);
  const [formError, setFormError] = useState<string | null>(null);
  const { updateRules, isUpdating, updateError } = useWeatherRules(null);

  const handleChange = useCallback(
    (metric: keyof WeatherRulesView, severity: (typeof SEVERITY_ORDER)[number], e: React.ChangeEvent<HTMLInputElement>) => {
      setForm((prev) => ({ ...prev, [metric]: { ...prev[metric], [severity]: parseValue(e.target.value) ?? 0 } }));
    },
    []
  );

  const handleResetDefault = useCallback(() => {
    setForm(DEFAULT_RULES);
    setFormError(null);
  }, []);

  const handleCancel = useCallback(() => {
    // 由父组件控制 editMode 切换，这里仅重置表单
    setForm(rules ?? DEFAULT_RULES);
    setFormError(null);
  }, [rules]);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    try {
      await updateRules(form);
      void refetch();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : "保存失败");
    }
  };

  return (
    <form className="ingest-form" onSubmit={handleSave}>
      <div className="ingest-grid">
        <div style={{ gridColumn: "1 / -1" }}>
          <h3 style={{ margin: "0 0 12px 0", fontSize: "14px" }}>气温门限（°C）</h3>
          {SEVERITY_ORDER.map((s) => (
            <label className="ingest-field" key={s}>
              <span className="filter-label">{SEVERITY_LABELS[s]} ({s})</span>
              <input
                className="filter-input"
                type="number"
                step="0.1"
                min="0"
                value={form.temperatureC[s] ?? ""}
                onChange={(e) => handleChange("temperatureC", s, e)}
                placeholder="门限值"
              />
            </label>
          ))}
        </div>
        <div style={{ gridColumn: "1 / -1" }}>
          <h3 style={{ margin: "0 0 12px 0", fontSize: "14px" }}>降水门限（mm）</h3>
          {SEVERITY_ORDER.map((s) => (
            <label className="ingest-field" key={s}>
              <span className="filter-label">{SEVERITY_LABELS[s]} ({s})</span>
              <input
                className="filter-input"
                type="number"
                step="0.1"
                min="0"
                value={form.precipitationMm[s] ?? ""}
                onChange={(e) => handleChange("precipitationMm", s, e)}
                placeholder="门限值"
              />
            </label>
          ))}
        </div>
      </div>
      {formError && <span className="error-inline" role="alert">{formError}</span>}
      <div className="ingest-actions">
        <button type="button" className="button button-quiet" onClick={handleResetDefault}>
          重置为默认
        </button>
        <button type="submit" className="button button-primary" disabled={isUpdating}>
          {isUpdating ? "保存中…" : "保存门限"}
        </button>
        <button type="button" className="button button-quiet" onClick={handleCancel}>
          取消
        </button>
      </div>
      {updateError && <div className="error-inline" role="alert">{updateError.message}</div>}
    </form>
  );
}