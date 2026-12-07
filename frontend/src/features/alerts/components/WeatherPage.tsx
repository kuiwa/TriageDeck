import React from "react";
import { WeatherRulesPanel } from "./WeatherRulesPanel";
import { WeatherCollectPanel } from "./WeatherCollectPanel";

export function WeatherPage({
  accessToken,
  canConfigure,
  permissionsLoading,
}: {
  accessToken: string | null;
  canConfigure: boolean;
  permissionsLoading: boolean;
}) {
  return (
    <>
      <section className="dashboard-heading" aria-labelledby="weather-title">
        <div>
          <p className="eyebrow">Weather management</p>
          <h2 className="page-title" id="weather-title">天气管理</h2>
          <p className="page-description">
            配置天气告警门限并手动触发采集。门限保存后立即生效，无需重启后端。
          </p>
        </div>
      </section>
      <div style={{ display: "flex", flexDirection: "column", gap: "16px" }}>
        <WeatherRulesPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
        <WeatherCollectPanel
          accessToken={accessToken}
          canConfigure={canConfigure}
          permissionsLoading={permissionsLoading}
        />
      </div>
    </>
  );
}