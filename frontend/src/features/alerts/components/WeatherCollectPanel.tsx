import React, { useState } from "react";
import type { WeatherCollectResult } from "../../../shared/api/apiClient";
import { useWeatherCollect } from "../hooks/useWeatherCollect";

interface WeatherCollectPanelProps {
  accessToken: string | null;
  canConfigure: boolean;
  permissionsLoading: boolean;
}

export function WeatherCollectPanel({
  accessToken,
  canConfigure,
  permissionsLoading,
}: WeatherCollectPanelProps) {
  const [result, setResult] = useState<WeatherCollectResult | null>(null);
  const [error, setError] = useState<string | null>(null);

  const collect = useWeatherCollect(accessToken);

  const handleCollect = async () => {
    setResult(null);
    setError(null);
    try {
      setResult(await collect.mutateAsync());
    } catch (err) {
      setError(err instanceof Error ? err.message : "采集触发失败");
    }
  };

  const disabled = permissionsLoading || !canConfigure || !accessToken || collect.isPending;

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
          disabled={disabled}
          title={
            permissionsLoading
              ? "正在加载权限…"
              : canConfigure
                ? undefined
                : "缺少 weather:configure 权限"
          }
        >
          {collect.isPending ? "采集中…" : "立即采集所有城市"}
        </button>
        {permissionsLoading ? (
          <span className="detail-caption" role="note">正在加载权限…</span>
        ) : (
          !canConfigure && (
            <span className="detail-caption" role="note">
              当前账号缺少 weather:configure 权限，无法触发采集。
            </span>
          )
        )}
      </div>
      {result && (
        <div style={{ marginTop: 12 }}>
          {result.count === 0 ? (
            <div className="detail-caption">{result.message ?? "没有已注册城市"}</div>
          ) : (
            <div className="detail-caption">
              已触发 {result.count} 个城市：成功 {result.succeeded}，失败 {result.failed}
            </div>
          )}
          {result.failures.length > 0 && (
            <ul className="detail-caption" style={{ margin: "8px 0 0 18px" }}>
              {result.failures.map((failure) => (
                <li key={failure.location}>
                  {failure.location}：{failure.reason}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
      {error && <div className="error-inline" role="alert" style={{ marginTop: 12 }}>{error}</div>}
    </section>
  );
}