# Bugfix：天气事件时间与重复时间点

- 输入：`alert/.../weather/WeatherKafkaConsumerService.java`、`OpenMeteoAdapter.java`、
  `WeatherCollector.java`、`docs/adr/0016`、`docs/adr/0018`、`docs/02b-contract.md`、
  `frontend/src/features/alerts/components/AlertDetailPanel.tsx`；线上表现：同一时间点 3 条相同天气事件、手动采集后时间不是当前时间。
- 结果：`./gradlew :alert:test`、`cd frontend && npm run typecheck && npm run build` 一次通过。
- 人工改动：无。

## 根因

- Open-Meteo `current.time` 为 15 分钟粒度（实测 `interval: 900` 秒），同一 `observedAt` 持续 15 分钟；
  采集器默认每 5 分钟轮询，因此同一观测时间被采集 3 次。
- 消费者把 `observedAt` 当作告警 `occurredAt`，导致 3 条事件时间/消息完全相同，且手动采集后展示的是供应商取整时间。

## 修复

- 天气日报 `occurredAt` 改用实际采集时间 `collectedAt`；`observedAt` 与 `collectedAt` 写入告警 payload。
- 天气详情摘要新增「供应商观测时间」「实际采集时间」两项。
- 保留每次采集新增一条事件的现有行为，不做合并/去重；不改 DDL、不改 fingerprint 与每日一条告警语义。
