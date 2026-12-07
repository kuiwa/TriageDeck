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

interface WeatherRulesEditFormProps {
  onSave: (rules: WeatherRulesView) => Promise<void>;
  onCancel: () => void;
  initialRules: WeatherRulesView;
  isUpdating: boolean;
  updateError: Error | null;
}

export function WeatherRulesEditForm({
  onSave,
  onCancel,
  initialRules,
  isUpdating,
  updateError,
}: WeatherRulesEditFormProps) {
  const [form, setForm] = useState<WeatherRulesView>(initialRules);
  const [formError, setFormError] = useState<string | null>(null);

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

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    try {
      await onSave(form);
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
        <button type="button" className="button button-quiet" onClick={onCancel}>
          取消
        </button>
      </div>
      {updateError && <div className="error-inline" role="alert">{updateError.message}</div>}
    </form>
  );
}