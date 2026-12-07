import React, { useState } from "react";
import { useWeatherCollect } from "../hooks/useWeatherCollect";

export function WeatherCollectPanel() {
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const collect = useWeatherCollect(null);

  const handleCollect = async () => {
    setMessage(null);
    setError(null);
    try {
      const result = await collect.mutateAsync(undefined);
      setMessage(`已触发 ${result.count} 个城市的天气采集`);
      setTimeout(() => setMessage(null), 5000);
    } catch (err) {
      setError(err instanceof Error ? err.message : "采集触发失败");
    }
  };

  return (
    <section className="alert-card" aria-labelledby="weather-collect-title">
      <div className="audit-card-header">
        <div>
          <h2 className="section-title" id="weather-collect-title">手动天气采集</h2>
          <p className="section-caption">
            立即对所有已注册城市执行一次 Open-Meteo 采集并发布到 Kafka。采集后天气告警会按规则评估并落库。
          </p>
        </div>
      </div>
      <div className="ingest-actions">
        <button
          type="button"
          className="button button-primary"
          onClick={handleCollect}
          disabled={collect.isPending}
        >
          {collect.isPending ? "采集中…" : "立即采集所有城市"}
        </button>
        {collect.isError && (
          <span className="error-inline" role="alert">{collect.error.message}</span>
        )}
      </div>
      {message && <div className="detail-caption" style={{ marginTop: 12 }}>{message}</div>}
      {error && <div className="error-inline" role="alert">{error}</div>}
    </section>
  );
}