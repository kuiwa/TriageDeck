# ADR-0018 天气多级分级与每日告警

- 状态：接受，已实施
- 日期：2026-12-06
- 影响：`alert` 天气规则/告警生命周期、天气配置契约、前端天气告警详情
- 依赖：ADR-0016、ADR-0017；本 ADR 的日报日切策略替代 ADR-0016 §5 的连续两次低温恢复策略，并以 JSON 门限替代 ADR-0017 的城市级高温/恢复门限字段

## 背景

ADR-0017 增加了天气城市注册与手动采集 API，但没有前端展示。当前天气消费者仍使用固定的 38°C / 35°C 温度门限，只产生 `HIGH` 告警，且自愈逻辑与两次连续低温采集绑定。城市配置 API 中的门限没有被消费者读取。

需要支持通过 JSON 配置多个严重级别门限，并将同一城市同一天的观测归并为一条告警，在次日自动结束该日告警。

## 决策

### 1. 规则来自部署提供的 JSON 文件

- 新增 `app.weather.rules-file`，默认读取 classpath 的 `weather-alert-rules.json`；部署可用 `WEATHER_RULES_FILE` 指向只读挂载文件。配置在应用启动时加载，修改后重启生效。
- JSON 包含 `temperatureC` 与 `precipitationMm` 两组门限，键仅允许 `LOW`、`MEDIUM`、`HIGH`、`CRITICAL`，门限值为数字，比较方式为 `观测值 >= 门限`。每组门限须随严重度单调递增。
- `INFO` 是隐式默认等级：观测未达到任何已配置门限时为 `INFO`。出厂 JSON 两组门限为空，不臆定气象预警数值；部署方需按业务填写。
- 一次观测的天气告警级别为温度与当前降水（Open-Meteo `current.precipitation`，mm）各自分级结果中的较高者。缺失的可选降水值不参与比较。
- 无效 JSON、未知级别、非数字或不单调门限在启动时显式报错，不降级为静默默认值。

默认规则文件（部署环境可添加各级数值门限）：

```json
{
  "temperatureC": {},
  "precipitationMm": {}
}
```

### 2. 每城市每天一条活动告警

- 以 `source=OPEN_METEO`、`type=WEATHER`、城市 `resourceId` 和 `eventCode=WEATHER_DAILY_<yyyyMMdd>` 构成每日稳定告警身份；日期从观测时间转换到 `Asia/Shanghai` 后得到。
- 每个城市当天第一次成功观测即创建/更新一条告警；未触发更高等级时为 `INFO`。每次后续有效观测仍写入事件证据和最新 payload。
- 天气日报的事件时间（`occurredAt`，以及 `alerts_active.first_seen_at` / `last_seen_at`）取本系统实际采集时间 `collectedAt`，不使用供应商观测时间 `observedAt`。Open-Meteo 的 `current.time` 为 15 分钟粒度，而采集周期可能更短，把 `observedAt` 当作事件时间会让多次采集在详情页出现完全相同的时间点。`observedAt` 保留在 payload 中用于溯源。
- 活动告警等级跟随当天最新观测，可升级也可降级。为不改变其他来源“只升不降”的 upsert 语义，天气消费后使用限定在天气日报记录上的更新操作设置当前 severity。
- payload 保存业务日期、供应商观测时间、实际采集时间、温度、降水值、单位及用于本次判断的门限，供详情页解释级别。

### 3. 次日零点系统清除

- `alert` 定时任务按 `Asia/Shanghai` 每日零点清除所有前一自然日仍活动的天气日报告警。
- 复用 `AlertClearService` 原子移动、审计和 `alert.cleared` 提交后事件；`clear_mode=SYSTEM`，原因说明日报已过期。
- 日切过期替代天气的“两次低于恢复门限”自动恢复；手动摄入告警及其他来源不变。不新增表或依赖。

### 4. API 与前端

- `POST /api/weather/locations` 只注册城市。门限从 JSON 读取，不再接受旧的 `highThreshold` / `recoverThreshold` 请求字段。
- 前端在天气告警详情中展示城市日期、当前严重级别、气温/降水值和当次采用的门限；不提供 JSON 规则编辑器。原始 payload 仍保留在现有详情区域。

## 契约/代码改动清单

- 新增本 ADR；更新 `docs/00-index.md`、`docs/02-design.md`、`docs/02b-contract.md`、`docs/api/openapi.yaml`、`docs/lld/02-alert.md`、`docs/03-scope-v1.md` 与 `docs/traceability.md`。
- `alert`：JSON 门限读取/校验、天气分级、每日 fingerprint、天气日报 severity 更新、零点 SYSTEM 过期；更新城市注册 API。
- `alert/src/main/resources/weather-alert-rules.json`：安全缺省（无数值门限，INFO）。
- `docker-compose.yml` / `.env.example`：以只读挂载提供可部署 JSON 规则文件。
- `docs/api/openapi.yaml` 与 `frontend/src/shared/api/schema.d.ts`：同步天气城市与手动采集契约。
- `frontend/src/features/alerts/components/AlertDetailPanel.tsx` 与 `frontend/src/styles.css`：天气专用观测摘要。
- `alert` 天气测试与前端 TypeScript 构建验证。

## 测试计划

- 规则 JSON 的有效/无效格式、门限单调性、边界值、默认 INFO、气温与降水严重度合并。
- 同一城市同一业务日多次观测使用同一 eventCode；最新严重度允许升降；不同日期使用不同 eventCode。
- 零点任务只清除过期天气日报告警，使用 SYSTEM 清除；不影响当天及非天气告警。
- 城市注册契约不再接受每城市门限参数；前端天气详情能安全解析未知 payload 并展示字段。
- 运行 `./gradlew :alert:test`、`cd frontend && npm run build`。

## 替代方案

- 继续硬编码温度阈值：无法由部署环境按等级调整，拒绝。
- 每次天气观测创建独立告警：活动列表噪声过大，拒绝。
- 温度回落后立即清除：与“每天一条”的生命周期冲突，改为次日过期。
- 通过 UI 编辑并持久化规则：需要新的管理 API 与持久化设计，超出本次范围。
- 新增规则数据库表：需要 DDL/迁移，当前文件配置已满足本次需求，拒绝。

## 后果

### 正面

- 每城每日只有一条活动天气告警，级别和 payload 反映当天最新观测。
- 门限可通过部署 JSON 调整；数值不写死在业务代码中。
- 天气告警按自然日自动归档，继续使用现有清除、审计和通知链路。

### 代价与限制

- 改 JSON 后需重启应用；没有热加载与前端编辑。
- 空门限配置仅产生 `INFO`；部署方负责提供业务认可的数值，系统不宣称其为官方气象预警标准。
- 单条日报会覆盖上一条最新 payload；历史事件仍保留现有最近 50 条证据。
- 每日清除依赖调度器运行；停机跨过零点后，应用恢复时应补清所有过期日报。

## 提交记录

- `95519e4` T16(alert): 天气分级与日报展示 [ai-assisted]
