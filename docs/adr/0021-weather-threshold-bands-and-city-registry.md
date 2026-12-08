# ADR-0021 天气门限双区间、城市覆盖与注册表持久化

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`alert` 天气规则模型与端点、前端天气管理页、`app.weather.registry-file`
- 依赖：ADR-0016（天气来源）、ADR-0017（动态配置）、ADR-0018（日报告警）、ADR-0020（配置默认值）

## 背景

原天气门限是「一个等级一个数，观测值 ≥ 门限」的单向模型，存在三个实际缺口：

1. 只支持高温预警。低温（如 ≤5°C）无法表达；同一个等级也无法同时表达「高于 38」与「低于 5」两种 CRITICAL。
2. 前端输入框 `min=0`，负温度无法配置。
3. 门限是全局单份，不同城市无法覆盖；城市注册只存内存，重启丢失，也没有删除入口。

## 决策

### 1. 门限 v2：高温 + 低温双区间，按城市覆盖

规则文件改为：

```json
{
  "version": 2,
  "defaults": {
    "temperature": { "high": { "LOW": 30 }, "low": { "CRITICAL": -5 } },
    "precipitation": { "high": { "LOW": 5 } }
  },
  "cities": { "chengdu": { "temperature": { "low": { "CRITICAL": 5 } } } }
}
```

- 高温：`value >= threshold`，级别升高门限递增。
- 低温：`value <= threshold`，级别升高门限递减（允许负值）。
- 每个指标取各方向命中的最严重级别，气温与降水再取较高者；都不命中为 `INFO`。
- `cities` 按方向浅合并到 `defaults`；`GET/PUT /api/weather/rules` 额外返回 `effective`，由后端统一计算，避免前端重复实现合并逻辑。
- 兼容旧的扁平格式：读取时视为默认高温/降水序列，首次保存升级为 v2。

### 2. 城市注册表持久化到本地 JSON

- 新增 `app.weather.registry-file`（默认 `file:./weather/weather-registry.json`，容器用 `WEATHER_REGISTRY_FILE` 指向可写目录）。
- 添加/删除城市后尽力写盘；路径不可写时仅更新内存并记录告警日志，不阻断功能。
- 注册表为空时仍回退 `app.weather.locations`，保持旧部署行为。

### 3. 删除城市 = 停止采集，不删除告警

- 删除只移除注册项，后续采集与迟到观测都不再生成该城市告警；
- 已有 `WEATHER_DAILY_*` 仍在零点由 `WeatherAlertExpiryService` 清理；
- 重新添加后，同一天同一 `eventCode` 命中既有行，继续更新级别与 `occurrenceCount`。

### 4. 新增只读观测端点

`GET /api/weather/observations`（`alert:read`）返回某城市某业务日期的观测点与实时级别，供前端 SVG 曲线使用；不返回原始供应商 payload。

## 影响

- `WeatherRuleService` 重写为 `ThresholdPolicy` 模型；`WeatherKafkaConsumerService` 按城市评估并在 message 中附带生效门限。
- 前端门限编辑改为滑块 + 数字输入 + 色带预览；新增城市管理面板与温度曲线。
- 契约：`docs/api/openapi.yaml` 新增 #17/#18/#19 与 v2 schema；`docs/02b-contract.md §2.9、§3` 同步。

## 负面与缓解

- v2 结构比旧的扁平结构复杂：通过 `effective` 与兼容读取降低理解成本。
- 注册表是本地文件，多副本部署时各副本独立：当前为单进程部署，若横向扩展需改为数据库表（另立 ADR）。
