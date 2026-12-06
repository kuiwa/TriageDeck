# ADR-0017 天气动态配置与手动拉取

- 状态：接受，已实施
- 日期：2026-12-06
- 影响：`alert` 模块新增管理端点、`security` Casbin 策略、`02b-contract.md` 契约

## 背景

阶段 1 实现了固定地点（chengdu、beijing）的定时天气采集，但缺乏运行时增减城市与调整告警门限的能力，且只有定时任务，无手动触发采集的手段。外部 Open-Meteo 免费服务虽无硬性次数上限，但建议低频轮询；期望在需要时可手动触发一次全部城市的采集。

## 决策

### 1. 内存注册表 + 管理端点（优先，避免新增 DDL）

新增 `alert` 模块内存注册表 `WeatherConfigService`（`ConcurrentHashMap`），维护城市 → 高温门限 / 恢复门限 的映射（缺省 38°C / 35°C）。添加后立即生效，重启后丢失；如需持久化，另开 ADR + Flyway 迁移。

### 2. 两个管理端点，全部通过 Casbin 授权

- `POST /api/weather/locations`：注册/更新一个城市及其可选门限；
- `POST /api/weather/collect`：立即对**所有已注册城市**各执行一次 Open-Meteo 采集并发布 `weather.observation`。

两个端点均标注 `@RequirePermission(obj = "weather", act = "configure")`，**不在 Java 代码中判断角色**，是否允许完全由 Casbin `policy.csv` 决定。首期只给 `admin`。

### 3. 采集源改为从注册表读城市

`WeatherCollector` 的定时任务改为从 `WeatherConfigService` 读取待采集城市列表，为空时回退 `app.weather.locations`；手动拉取端点复用同一采集逻辑，对注册表中的全部城市执行一次。

## 契约/代码改动清单

- `docs/adr/0017-weather-dynamic-config.md`：本 ADR
- `docs/02b-contract.md` §5.1：新增 `weather` obj 与 `configure` act
- `docs/02b-contract.md` §3：新增 `#14 POST /api/weather/locations`、`#15 POST /api/weather/collect`
- `security/src/main/resources/casbin/policy.csv`：新增 `p, admin, weather, configure`
- `alert/.../weather/WeatherConfigService.java`：新建内存注册表
- `alert/.../weather/WeatherCollector.java`：从注册表读城市，为空回退配置
- `alert/.../api/WeatherConfigController.java`：新建两个管理端点
- `alert/.../test/.../WeatherConfigControllerTest.java`：单元测试
- `docs/ai-log/T15-weather-config.md`：三行实施记录

## 测试计划

- `WeatherConfigControllerTest`：添加城市后下次调度使用新地点/门限；手动拉取触发所有城市采集；非 admin 返回 403（经 Casbin，不依赖代码判断角色）。

## 替代方案

- 数据库持久化城市与门限：需新增 DDL 表、契约 §2 逐列、Flyway 迁移，工作量更大，留二期。
- 代码内硬编码 `admin` 判断：违反 Casbin 授权原则，拒绝。

## 后果

- 正：运行时可增减城市与门限，手动可触发全部城市采集；无新增依赖；权限经 Casbin 集中管理。
- 负：内存注册表重启丢失，需手动重新注册城市。

## 提交记录

- 250f051 weather(alert): 动态配置与手动拉取（ADR-0017）[ai-assisted]
