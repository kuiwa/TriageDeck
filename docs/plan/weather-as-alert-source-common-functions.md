# TriageDeck 天气自动告警接入方案（附通用采集扩展设计）

> 用途：本文件是给 AI Agent（或你自己）执行开发任务的**需求规格 + 技术设计 + 验收标准**。
> 目标读者：负责落地代码的 Agent。请按「实施顺序」逐阶段交付，每阶段结束对照验收清单自检。

---

## 0. 背景与目标

TriageDeck 是模块化单体项目（Java 21 + Keycloak + Kafka + Redis + Docker），其中「安全与告警」模块目前已支持**手动创建告警**，但缺少真实的自动触发链路，导致告警模块更像一个静态展示页。

四个基础组件在本方案中各自的职责，写代码时不要越界：

| 组件 | 在本方案里的职责 |
|---|---|
| Keycloak | 只保护面向用户的管理接口（`/api/alerts/**`），内部采集接口不走它 |
| Redis | 冷却键、去重锁、采集幂等缓存、连续失败计数 |
| Kafka | 可选，做采集与规则评估的解耦；第一阶段不开 |
| Docker | 本地一键起 MySQL + Redis + Kafka + Keycloak |

本次要解决的核心问题：

1. 让告警系统**自己产生告警**，而不是等人手点。
2. 引入一个**真实、免费、每天数据都在变化**的外部数据源（天气），走完整链路：采集 → 规则判断 → 告警生成 → 降噪 → 自动恢复 → 展示。
3. 增加**外部定时触发器**（GitHub Actions），演示「系统内调度 + 外部调度」双通道。
4. 告警必须能区分来源（手动 / 内部调度 / GitHub Actions），且能还原原始数据。

最终验收标准一句话：**打开告警列表，能看到带「天气」来源标签、带真实温度数值、有完整生命周期（产生 → 可能在冷却期内不重复 → 条件恢复后自动关闭）的告警，且不依赖任何人手动操作。**

---

## 1. 数据源设计

### 1.1 选定接口：Open-Meteo

- 基础地址：`https://api.open-meteo.com/v1/forecast`
- 空气质量地址：`https://air-quality-api.open-meteo.com/v1/air-quality`
- 特点：无需 API Key、免费（非商业用途）、返回 JSON、支持时区参数。
- 使用约束：免费额度用于**低频轮询**完全够用（每 10~30 分钟一次，单机量级）；不要做秒级轮询，不要批量刷城市。必须设置超时与重试上限。

### 1.2 具体请求

**实时 + 未来预报（主接口）**

```
GET https://api.open-meteo.com/v1/forecast
  ?latitude=30.5728
  &longitude=104.0668
  &current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m,wind_gusts_10m
  &hourly=temperature_2m,precipitation,precipitation_probability,wind_speed_10m
  &daily=temperature_2m_max,temperature_2m_min,precipitation_sum,wind_speed_10m_max
  &timezone=Asia%2FShanghai
  &forecast_days=2
```

坐标说明：30.5728 / 104.0668 为成都市中心。**城市与坐标必须做成配置项**（`triagedeck.weather.locations[0].name / latitude / longitude`），不要硬编码在采集类里。

**空气质量（可选，第二阶段加）**

```
GET https://air-quality-api.open-meteo.com/v1/air-quality
  ?latitude=30.5728&longitude=104.0668
  &current=pm2_5,pm10,us_aqi
  &timezone=Asia%2FShanghai
```

### 1.3 必须用到的返回字段

| 字段路径 | 含义 | 单位 |
|---|---|---|
| `current.time` | 观测时间（本地时区） | ISO8601 |
| `current.temperature_2m` | 当前气温 | ℃ |
| `current.apparent_temperature` | 体感温度 | ℃ |
| `current.relative_humidity_2m` | 相对湿度 | % |
| `current.precipitation` | 当前小时降水量 | mm |
| `current.weather_code` | WMO 天气代码 | 枚举数字 |
| `current.wind_speed_10m` | 10 米风速 | **km/h** |
| `current.wind_gusts_10m` | 阵风风速 | **km/h** |
| `hourly.precipitation[]` | 逐小时降水 | mm |
| `daily.temperature_2m_max/min[]` | 日最高/最低温 | ℃ |
| `current_units` | 单位声明 | 对象 |

> 易错点 1：Open-Meteo 风速默认单位是 **km/h**，正文里按 km/h 存储，规则判断时统一换算成 m/s（除以 3.6），换算函数只写一处。
> 易错点 2：`current_units` 可能因参数变化而变（比如加了 `wind_speed_unit=ms`），所以换算要读 `current_units.wind_speed_10m` 判断，不要写死。
> 易错点 3：接口返回的 `hourly.time` 是数组，取「未来 6 小时」要按 `current.time` 之后逐项匹配，不要按下标 0 硬取。

### 1.4 WMO 天气代码对照（判断雷暴 / 降雨用）

| 代码区间 | 含义 |
|---|---|
| 0–1 | 晴 / 基本晴 |
| 2–3 | 多云 / 阴 |
| 45, 48 | 雾 |
| 51–57 | 毛毛雨（轻/中/密） |
| 61–67 | 雨（小/中/大/冻雨） |
| 71–77 | 雪 |
| 80–82 | 阵雨（小/中/强） |
| 85–86 | 阵雪 |
| 95 | 雷暴 |
| 96, 99 | 雷暴伴冰雹 |

---

## 2. 数据模型设计

### 2.1 告警表新增字段

在现有 `alert` 表上增加（MySQL 示例，字段名可按现有规范调整）：

```sql
ALTER TABLE alert
  ADD COLUMN alert_source   VARCHAR(20)  NOT NULL DEFAULT 'MANUAL',  -- MANUAL / SCHEDULER / GITHUB_ACTION
  ADD COLUMN source_type    VARCHAR(20)  NULL,                        -- WEATHER / AIR_QUALITY / HTTP_PROBE / CERT / STOCK
  ADD COLUMN source_ref     VARCHAR(64)  NULL,                        -- 具体对象，例如 'chengdu'
  ADD COLUMN rule_code      VARCHAR(64)  NULL,                        -- 命中的规则编码
  ADD COLUMN dedup_key      VARCHAR(128) NULL,                        -- 去重指纹
  ADD COLUMN severity       VARCHAR(16)  NOT NULL DEFAULT 'WARNING',  -- INFO / WARNING / CRITICAL
  ADD COLUMN status         VARCHAR(16)  NOT NULL DEFAULT 'OPEN',     -- OPEN / ACK / CLEARED / SUPPRESSED
  ADD COLUMN first_trigger_at DATETIME   NULL,                        -- 首次触发时间（重复触发时不变）
  ADD COLUMN last_trigger_at  DATETIME   NULL,                        -- 最近一次触发时间
  ADD COLUMN trigger_count   INT         NOT NULL DEFAULT 1,
  ADD COLUMN cleared_at      DATETIME    NULL,
  ADD COLUMN raw_payload     JSON        NULL;                        -- 原始返回片段，便于追溯

CREATE UNIQUE INDEX uk_alert_dedup_open ON alert (dedup_key, status);
```

> 说明：`uk_alert_dedup_open` 是为了「同一 dedup_key 只允许存在一条未关闭告警」。如果 MySQL 版本对部分索引支持不好，可以退化成在 `AlertService` 里加分布式锁（Redis `SETNX`，见 3.4）或唯一索引只建在 `dedup_key + status` 上并自行控制状态取值。

### 2.2 天气快照表（可选但强烈建议）

用来做「变化率」规则与界面展示，不必每次查外部 API。

```sql
CREATE TABLE weather_snapshot (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  location_key VARCHAR(64) NOT NULL,      -- 'chengdu'
  observed_at DATETIME NOT NULL,          -- 对应 current.time
  temperature DECIMAL(5,2),
  apparent_temperature DECIMAL(5,2),
  humidity INT,
  precipitation DECIMAL(6,2),
  weather_code INT,
  wind_speed_kmh DECIMAL(6,2),
  wind_gust_kmh DECIMAL(6,2),
  raw_payload JSON,
  collected_at DATETIME NOT NULL,
  UNIQUE KEY uk_loc_observed (location_key, observed_at)
);
```

### 2.3 规则配置表（建议，便于后面加股票/证书规则）

```sql
CREATE TABLE alert_rule (
  rule_code     VARCHAR(64) PRIMARY KEY,
  rule_name     VARCHAR(128) NOT NULL,
  source_type   VARCHAR(20) NOT NULL,
  severity      VARCHAR(16) NOT NULL,
  enabled       TINYINT NOT NULL DEFAULT 1,
  cooldown_minutes INT NOT NULL DEFAULT 180,   -- 冷却期
  params_json   JSON,                          -- 阈值参数，如 {"threshold":35}
  description   VARCHAR(512)
);
```

第一阶段也可以先用 `application.yml` 配置规则，但**规则参数一定要外置**，不要写死在 if 里。

---

## 3. 告警规则设计（重点）

### 3.1 规则清单

| rule_code | 名称 | 触发条件 | 严重度 | 冷却 | 自动恢复条件 |
|---|---|---|---|---|---|
| `WEATHER_TEMP_HIGH` | 高温预警 | 当前气温 ≥ 35℃ | WARNING | 180 min | 气温 ≤ 33℃ 持续 2 次采集 |
| `WEATHER_TEMP_EXTREME` | 极端高温 | 当前气温 ≥ 37℃ | CRITICAL | 120 min | 气温 ≤ 35℃ |
| `WEATHER_TEMP_LOW` | 低温预警 | 当前气温 ≤ 0℃ | WARNING | 240 min | 气温 ≥ 2℃ |
| `WEATHER_TEMP_SWING` | 温度骤变 | 24 小时内温差 ≥ 10℃（对比 24h 前快照） | WARNING | 360 min | 温差回落至 < 8℃ |
| `WEATHER_RAIN_HEAVY` | 短时强降水 | 未来 6 小时累计降水 ≥ 25mm | WARNING | 180 min | 预报累计 < 15mm |
| `WEATHER_RAIN_STORM` | 暴雨预警 | 未来 6 小时累计降水 ≥ 50mm | CRITICAL | 120 min | 预报累计 < 30mm |
| `WEATHER_THUNDER` | 雷暴预警 | `weather_code ∈ {95,96,99}` | CRITICAL | 180 min | 天气代码不再属于该集合 |
| `WEATHER_WIND_STRONG` | 大风预警 | 阵风 ≥ 13.9 m/s（约 50 km/h，7 级） | WARNING | 180 min | 阵风 < 10.8 m/s |
| `WEATHER_WIND_GALE` | 强风预警 | 阵风 ≥ 20.8 m/s（约 75 km/h，9 级） | CRITICAL | 120 min | 阵风 < 17.2 m/s |
| `WEATHER_API_FAILURE` | 采集失败（元告警） | 连续 3 次采集异常（超时/非 200/解析失败） | WARNING | 360 min | 连续 2 次采集成功 |
| `AIR_QUALITY_BAD` | 空气污染 | `us_aqi ≥ 150` | WARNING | 360 min | `us_aqi < 120` |
| `AIR_QUALITY_SEVERE` | 重度污染 | `us_aqi ≥ 200` | CRITICAL | 180 min | `us_aqi < 170` |

阈值来源说明（写进规则描述，便于答辩/文档自洽）：
- 高温 35℃ 为中国气象局高温黄色预警常用起报线；37℃ 接近橙色。
- 短时强降水气象业务常以 1 小时 ≥ 20mm 或 3 小时 ≥ 30mm 计，这里取 6 小时 25mm / 50mm 作为演示阈值。
- 风力等级：6 级 10.8–13.8 m/s，7 级 13.9–17.1 m/s，9 级 20.8–24.4 m/s。
- 所有阈值都从 `alert_rule.params_json` 读取，允许运行时改，不重启服务。

### 3.2 规则判断的两层结构

**第一层：指标提取（Collector）**
把 HTTP 响应收敛成一个领域对象，不做任何判断：

```java
public record WeatherObservation(
        String locationKey,
        String cityName,
        OffsetDateTime observedAt,
        double temperature,
        double apparentTemperature,
        int humidity,
        double precipitation1h,
        int weatherCode,
        double windSpeedMs,
        double windGustMs,
        double next6hPrecipitation,
        double next24hMaxTemp,
        double next24hMinTemp,
        JsonNode raw
) {}
```

**第二层：规则评估（Rule）**

```java
public interface AlertRule {
    String ruleCode();
    Optional<AlertDraft> evaluate(EvaluationContext ctx);
}
```

`EvaluationContext` 至少包含：当前快照、上一快照、24 小时前快照、当前生效告警（同 dedup_key 那条）。

`AlertDraft` 至少包含：ruleCode、severity、title、description（含具体数值）、dedupKey、sourceType、sourceRef、rawPayload。

每条规则独立成类（`TempHighRule`、`RainHeavyRule`……），由 `RuleEngine` 遍历执行。**不要写一个巨型 if-else。**

### 3.3 dedup_key 设计（决定降噪效果）

格式：

```
{sourceType}:{sourceRef}:{ruleCode}:{timeBucket}
```

- `timeBucket` 取触发时间的**自然日**（`yyyyMMdd`）或「冷却窗口编号」，作用是让同一个规则同一天不会因为多次采集生成多条记录。
- 示例：`WEATHER:chengdu:WEATHER_TEMP_HIGH:20261204`
- 采集失败类告警不加 timeBucket，用固定 key：`WEATHER:chengdu:WEATHER_API_FAILURE`，因为它是持续性故障。

**去重逻辑（`AlertService.raiseAuto`）**：

1. 以 `dedup_key + status in (OPEN, ACK, SUPPRESSED)` 查已有告警。
2. 存在 → 只更新 `last_trigger_at`、`trigger_count + 1`、`raw_payload`、`description`（数值刷新），不新建。
3. 不存在 → 检查冷却期（同 `dedup_key` 最近一条 `CLEARED` 的时间是否在 `cooldown_minutes` 内），在冷却期内则直接丢弃并记录一条 debug 日志。
4. 都不满足 → 新建 `OPEN` 告警。

**自动恢复（`AlertService.autoClear`）**：

1. 规则同时实现 `Optional<ClearSignal> evaluateForClear(ctx)`，或在 `evaluate` 返回 `AlertDraft.clear()` 语义。
2. 对每条处于 `OPEN` 的自动告警，采集后调用对应规则判断是否满足恢复条件。
3. 满足 → `status = CLEARED`，`cleared_at = now`，写一条系统备注：「条件恢复：当前气温 32.1℃，低于恢复阈值 33℃」。
4. 恢复条件建议要求「连续 N 次采集满足」，避免数据抖动导致告警反复开关。

> 这一点是告警系统的灵魂。没有恢复和冷却，就是一串假数据；有了，就是一套有生命周期的监控。

### 3.4 Redis 键设计（必做，别让数据库扛这些）

Redis 在告警系统里的定位是**短期状态机 + 并发保护**，不承担持久化职责（真正的告警记录仍落 MySQL）。四类键：

| Key 格式 | 类型 | TTL | 用途 |
|---|---|---|---|
| `td:alert:dedup:{dedupKey}` | String（`alertId`） | 与冷却期一致（默认 180 min） | 快速判断「这条规则最近是否已触发过」，命中就直接跳过 DB 查询 |
| `td:alert:lock:{dedupKey}` | String | 10 s | `SET NX EX`，防并发重复创建同一 dedup_key 的告警（服务内调度 + GitHub Actions 可能同时到达） |
| `td:weather:obs:{locationKey}` | String（`observedAt`） | 2 h | 采集幂等：同一个 `observed_at` 不重复请求外部 API、不重复评估 |
| `td:weather:fail:{locationKey}` | String（计数器） | 24 h | 连续采集失败次数，达到 3 次触发 `WEATHER_API_FAILURE`；成功一次即 `DEL` |
| `td:alert:cooldown:{dedupKey}` | String | `cooldown_minutes` | 显式冷却标记，告警 `CLEARED` 后写入，冷却期内不再新建 |

**标准写入流程（`AlertService.raiseAuto` 的正确顺序）**：

```
1. SET td:alert:lock:{dedupKey} NX EX 10     → 拿不到锁，直接返回 MERGED（视为并发重复）
2. GET td:alert:cooldown:{dedupKey}          → 命中则返回 SKIPPED_COOLDOWN，释放锁
3. 查 DB：dedup_key 且 status in (OPEN, ACK)
      命中 → 更新 last_trigger_at / trigger_count / description / raw_payload，返回 MERGED
4. 新建告警，写 DB
5. SET td:alert:dedup:{dedupKey} = alertId EX cooldown
6. 释放锁（Lua 脚本比对 value 后删除，避免误删别人的锁）
```

**恢复流程**：`autoClear` 把状态改为 `CLEARED` 后，`DEL td:alert:dedup:{dedupKey}`，同时 `SET td:alert:cooldown:{dedupKey} = 1 EX cooldown_minutes`。

**实现要求**：
- 用 `StringRedisTemplate`，序列化统一 String，不要用 JDK 序列化（key 会变二进制，肉眼不可读）。
- 锁的释放必须用 Lua（`if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) end`），不能先 get 再 del。
- 所有 TTL 必须显式设置，禁止产生无过期键。
- Redis 不可用时要**降级**：捕获异常，退化为纯 DB 查询 + 数据库唯一索引兜底，不能让告警链路整体失败。

### 3.5 告警文案模板

标题：`[成都] 高温预警 - 当前 35.6℃`
正文（结构化，前端可直接渲染）：

```
当前气温 35.6℃（体感 38.2℃），湿度 62%，风速 8.4km/h。
触发规则：当前气温 ≥ 35℃。
建议处置：关注机房与办公区空调负载，检查服务器进风温度；提醒户外作业人员补水。
数据来源：Open-Meteo / 观测时间 2026-12-04 14:00
```

所有数字必须来自实际返回值，**禁止写死示例文案**。

---

## 4. 后端实现结构

### 4.1 模块划分（在现有告警模块内新增包）

```
com.kevivian.triagedeck.alert
├── collector
│   ├── WeatherApiClient        // HTTP 调用 + 超时 + 重试
│   ├── WeatherCollector        // 定时入口，编排采集 → 落库 → 评估
│   └── WeatherProperties       // @ConfigurationProperties 绑定配置
├── rule
│   ├── AlertRule               // 接口
│   ├── RuleEngine              // 遍历执行 + 异常隔离
│   ├── EvaluationContext
│   └── impl/                   // 各条具体规则
└── service
    ├── AlertService            // raiseAuto / autoClear / ack / close
    └── AlertDeduplicator       // 去重与冷却判断
```

### 4.2 配置（application.yml，遵循 YAML 优先、避免硬编码）

```yaml
triagedeck:
  weather:
    enabled: true
    base-url: https://api.open-meteo.com/v1/forecast
    air-quality-url: https://air-quality-api.open-meteo.com/v1/air-quality
    connect-timeout: 5s
    read-timeout: 8s
    max-retries: 2
    cron: "0 */30 * * * *"          # 每 30 分钟一次
    locations:
      - key: chengdu
        name: 成都
        latitude: 30.5728
        longitude: 104.0668
    failure-threshold: 3             # 连续失败几次触发采集失败告警
```

**要求**：用 `@ConfigurationProperties(prefix = "triagedeck.weather")` + `@EnableConfigurationProperties`，不要用 `@Value` 散落注入；`cron` 用 `@Scheduled(cron = "${triagedeck.weather.cron}")`。

### 4.3 调度

- 首选 Spring `@Scheduled`，因为要复用同一套 `AlertService` 与事务。
- 若后续任务变多（天气 + 证书 + HTTP 探测 + 股票），再引入 Quartz 或 Spring 的 `TaskScheduler` 统一管理，并记录任务执行日志表 `collector_run_log`（任务名、开始/结束、耗时、结果、错误信息）。
- 每个 location 的采集要 try-catch 隔离：一个城市失败不影响其他城市，更不能让异常冒泡终止整个调度线程。

### 4.4 HTTP 客户端

- 优先使用 Spring 6.1+ 的 `RestClient`（阻塞式、简单、JDK21 虚拟线程下性能足够）；如果要异步并发多城市，用 `WebClient`。
- 必须显式配置 connect/read 超时，禁止默认无限等待。
- 重试只针对网络超时与 5xx，4xx（参数错误）不重试。
- 解析用 Jackson `JsonNode` 或定义 DTO record，两者选一。建议 DTO + `@JsonIgnoreProperties(ignoreUnknown = true)`，比裸 `JsonNode` 好维护；`raw` 字段再单独保留原始 JSON 字符串。

### 4.5 接口（供 GitHub Actions 调用）

```http
POST /api/internal/alerts/auto
Header: X-TriageDeck-Token: <token>
Content-Type: application/json

{
  "ruleCode": "WEATHER_TEMP_HIGH",
  "sourceType": "WEATHER",
  "sourceRef": "chengdu",
  "severity": "WARNING",
  "title": "[成都] 高温预警 - 当前 35.6℃",
  "description": "当前气温 35.6℃（体感 38.2℃）...",
  "dedupKey": "WEATHER:chengdu:WEATHER_TEMP_HIGH:20261204",
  "rawPayload": { "temperature_2m": 35.6, "time": "2026-12-04T14:00" },
  "observedAt": "2026-12-04T14:00:00+08:00"
}
```

返回：

```json
{ "action": "CREATED", "alertId": 1024 }
```

`action` 取值：`CREATED` / `MERGED`（重复触发合并）/ `SKIPPED_COOLDOWN`（冷却期丢弃）。

**安全要求**：
- 该接口必须放在独立的内部路径下，用静态 Token（`X-TriageDeck-Token`）校验，Token 从环境变量读。
- 不能走用户 JWT，也不能匿名可访问；Keycloak 只保护面向用户的管理接口。
- 限流：同一 IP 每分钟最多 20 次。
- 建议只允许写入 `alert_source = GITHUB_ACTION` 的数据，避免外部调用伪造手动告警。

### 4.6 Kafka（可选增强）

若要体现模块化解耦，可让采集器发事件而不是直接写库：

- topic：`triagedeck.alert.raw`
- 消费者：`AlertRuleConsumer` 做规则评估与落库
- 好处：采集与告警生成解耦，GitHub Actions 也可以只发 Kafka 消息（通过一个内部转换接口）
- 注意：本地开发要保证 Kafka 可用，或加 `triagedeck.alert.mode=direct|kafka` 开关，别把简单链路搞复杂。**第一阶段不要上 Kafka，先把直连跑通。**

---

## 5. GitHub Actions 定时任务方案

### 5.1 定位（重要，避免重复告警）

GitHub Actions **不作为主采集通道**（cron 有 5–15 分钟延迟、可能被排队跳过），只承担两类职责：

| 职责 | 触发频率 | 作用 |
|---|---|---|
| 外部拨测式采集 | 每 30 分钟 | 从公网视角拉天气并调用 TriageDeck，验证「外部系统可以主动喂告警」 |
| 每日巡检报告 | 每天 08:00（北京时间） | 汇总前一日告警，生成 Markdown 报告并提交到仓库或发 Webhook |

因为 `dedup_key` 与告警合并逻辑是同一套，两路同时报也不会刷屏——这正是要演示的能力。

### 5.2 限制与注意事项

- `schedule` 的 cron 使用 **UTC**，北京时间 08:00 = UTC 00:00。
- 只有**默认分支**上的 workflow 才会被定时执行。
- 最小间隔 5 分钟，但实际延迟常见；不要指望准点。
- 高峰期（整点）容易排队，建议错开到 `:07`、`:37` 之类。
- 公共仓库免费额度充足；私有仓库会消耗 Actions 分钟数，30 分钟一次完全可接受。
- `schedule` 触发的任务若 60 天无仓库活动会自动停用，需要偶尔提交或有 `workflow_dispatch` 手动跑一次。
- Secrets 不会传给 fork 的 PR，注意分支策略。

### 5.3 Workflow 文件

路径：`.github/workflows/weather-alert.yml`

```yaml
name: Weather Alert Collector

on:
  schedule:
    # 每 30 分钟，错开整点；UTC 时间
    - cron: '7,37 * * * *'
  workflow_dispatch:
    inputs:
      force:
        description: '忽略冷却，强制触发一次'
        required: false
        default: 'false'

concurrency:
  group: weather-alert
  cancel-in-progress: false

jobs:
  collect:
    runs-on: ubuntu-latest
    timeout-minutes: 10
    steps:
      - uses: actions/checkout@v4

      - uses: actions/setup-python@v5
        with:
          python-version: '3.12'

      - name: Run weather check
        env:
          TRIAGEDECK_ENDPOINT: ${{ secrets.TRIAGEDECK_ALERT_ENDPOINT }}   # https://api.kevivian.com/api/internal/alerts/auto
          TRIAGEDECK_TOKEN: ${{ secrets.TRIAGEDECK_INTERNAL_TOKEN }}
          CITY_NAME: '成都'
          LATITUDE: '30.5728'
          LONGITUDE: '104.0668'
          LOCATION_KEY: 'chengdu'
          FORCE: ${{ github.event.inputs.force || 'false' }}
        run: python .github/scripts/weather_check.py
```

### 5.4 采集脚本

路径：`.github/scripts/weather_check.py`

```python
import json, os, sys, datetime, urllib.parse, urllib.request

API = "https://api.open-meteo.com/v1/forecast"
TIMEOUT = 10

def fetch(lat, lon):
    params = {
        "latitude": lat, "longitude": lon,
        "current": "temperature_2m,relative_humidity_2m,apparent_temperature,"
                   "precipitation,weather_code,wind_speed_10m,wind_gusts_10m",
        "hourly": "precipitation",
        "timezone": "Asia/Shanghai",
        "forecast_days": 2,
    }
    url = API + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": "TriageDeck-Action"})
    with urllib.request.urlopen(req, timeout=TIMEOUT) as resp:
        return json.loads(resp.read().decode())

def next6h_precip(data):
    cur = data["current"]["time"]
    times, vals = data["hourly"]["time"], data["hourly"]["precipitation"]
    try:
        idx = times.index(cur)
    except ValueError:
        return 0.0
    return round(sum(vals[idx: idx + 6]), 2)

def build_alerts(d, city, key):
    cur = d["current"]
    t = cur["temperature_2m"]
    gust_ms = cur["wind_gusts_10m"] / 3.6
    rain6 = next6h_precip(d)
    code = cur["weather_code"]
    bucket = datetime.datetime.now().strftime("%Y%m%d")
    base = {"sourceType": "WEATHER", "sourceRef": key, "observedAt": cur["time"]}
    out = []

    def add(rule, sev, title, desc):
        out.append({
            **base, "ruleCode": rule, "severity": sev, "title": title,
            "description": desc, "rawPayload": cur,
            "dedupKey": f"WEATHER:{key}:{rule}:{bucket}",
        })

    if t >= 37:
        add("WEATHER_TEMP_EXTREME", "CRITICAL", f"[{city}] 极端高温 - {t}℃",
            f"当前气温 {t}℃，体感 {cur['apparent_temperature']}℃，已触发极端高温阈值 37℃。")
    elif t >= 35:
        add("WEATHER_TEMP_HIGH", "WARNING", f"[{city}] 高温预警 - {t}℃",
            f"当前气温 {t}℃，体感 {cur['apparent_temperature']}℃，已触发高温阈值 35℃。")
    if rain6 >= 50:
        add("WEATHER_RAIN_STORM", "CRITICAL", f"[{city}] 暴雨预警 - 未来6h {rain6}mm",
            f"未来 6 小时累计降水 {rain6}mm，超过 50mm 暴雨阈值。")
    elif rain6 >= 25:
        add("WEATHER_RAIN_HEAVY", "WARNING", f"[{city}] 短时强降水 - 未来6h {rain6}mm",
            f"未来 6 小时累计降水 {rain6}mm，超过 25mm 阈值。")
    if code in (95, 96, 99):
        add("WEATHER_THUNDER", "CRITICAL", f"[{city}] 雷暴预警",
            f"当前天气代码 {code}，存在雷暴/冰雹风险。")
    if gust_ms >= 20.8:
        add("WEATHER_WIND_GALE", "CRITICAL", f"[{city}] 强风预警 - 阵风 {gust_ms:.1f}m/s",
            f"阵风 {gust_ms:.1f} m/s，达到 9 级。")
    elif gust_ms >= 13.9:
        add("WEATHER_WIND_STRONG", "WARNING", f"[{city}] 大风预警 - 阵风 {gust_ms:.1f}m/s",
            f"阵风 {gust_ms:.1f} m/s，达到 7 级。")
    return out

def push(alert):
    endpoint = os.environ["TRIAGEDECK_ENDPOINT"]
    token = os.environ["TRIAGEDECK_TOKEN"]
    body = json.dumps(alert, ensure_ascii=False).encode()
    req = urllib.request.Request(endpoint, data=body, method="POST",
        headers={"Content-Type": "application/json", "X-TriageDeck-Token": token})
    with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
        print(alert["ruleCode"], "->", r.read().decode())

def main():
    if os.environ.get("FORCE") == "true":
        print("force mode: cooldown ignored on server side")
    data = fetch(os.environ["LATITUDE"], os.environ["LONGITUDE"])
    alerts = build_alerts(data, os.environ["CITY_NAME"], os.environ["LOCATION_KEY"])
    if not alerts:
        print("no threshold hit, nothing to send")
        return
    for a in alerts:
        push(a)

if __name__ == "__main__":
    try:
        main()
    except Exception as e:
        print(f"collector failed: {e}", file=sys.stderr)
        sys.exit(1)
```

> 说明：脚本里阈值与后端规则**重复了一份**，这是刻意的——GitHub 侧是「无状态外部探针」，必须自己判断；后端再判一次做兜底。要避免两边不一致，可在文档里注明「以 `alert_rule` 表为准，改阈值必须同时改脚本」，或把阈值放进仓库的 `config/weather-thresholds.json` 由两侧共同读取（推荐后者）。

### 5.5 Secrets 配置

在仓库 Settings → Secrets and variables → Actions 添加：

- `TRIAGEDECK_ALERT_ENDPOINT`：`https://api.kevivian.com/api/internal/alerts/auto`（注意走 HTTPS，Cloudflare 侧确认该路径不被 WAF 拦截 POST）
- `TRIAGEDECK_INTERNAL_TOKEN`：与后端环境变量 `TRIAGEDECK_INTERNAL_TOKEN` 一致，长度 ≥ 32 位随机串

**不要**把 token 写进 workflow 明文，也不要写进仓库变量（variables 是可读的，secrets 才是加密的）。

### 5.6 每日巡检报告（第二个 workflow）

`.github/workflows/daily-alert-report.yml`，`cron: '0 0 * * *'`（UTC 00:00 = 北京 08:00）：

1. 调 `GET /api/internal/alerts/summary?date=yesterday` 拿统计（按来源、按规则、按严重度计数）；
2. 用模板生成 `reports/alert-YYYY-MM-DD.md`；
3. 用 `peter-evans/create-pull-request` 提交，或 `curl` 推到飞书/钉钉 Webhook。

这一步能展示「告警系统对外输出」的完整闭环，也是很好的展示素材。

---

## 6. 前端展示要求

1. 告警列表增加「来源」列：手动 / 系统调度 / GitHub Actions，用不同颜色的 Tag 区分。
2. 增加「数据来源详情」抽屉：展示 `raw_payload` 格式化 JSON、规则编码、首次/最近触发时间、触发次数。
3. `trigger_count > 1` 的告警显示「已重复触发 N 次」角标，用来证明降噪生效。
4. 顶部卡片增加「最近一次采集时间」和「采集器健康状态」，采集失败时卡片变黄。
5. 自动恢复的告警在列表里灰色显示，并展示恢复原因。
6. 不要给自动告警提供「编辑内容」入口，只允许确认（ACK）和关闭；自动告警的正文由系统生成。

---

## 7. 实施顺序（按阶段交付，每阶段可独立验收）

### 阶段 1：最小闭环（1~2 天）
1. `WeatherProperties` + `application.yml` 配置
2. `WeatherApiClient`（含超时、重试、日志）
3. `WeatherCollector` 定时任务 + `weather_snapshot` 落库
4. 只实现 `WEATHER_TEMP_HIGH` / `WEATHER_TEMP_EXTREME` 两条规则
5. `AlertService.raiseAuto` 支持 `dedup_key` 合并
6. 前端展示来源标签与原始数据

**验收**：手动把阈值改成 20℃，等一个调度周期，列表出现一条来源为「系统调度」的高温告警；再等一个周期，该告警 `trigger_count` 变成 2，而不是新增一条。

### 阶段 2：规则完善与生命周期（2~3 天）
1. 补齐降水、雷暴、大风、温变规则
2. 实现 `autoClear` 与冷却期
3. 采集失败元告警 + 连续失败计数
4. 规则参数迁移到 `alert_rule` 表（或 yaml + 运行时可刷新）

**验收**：把阈值调回正常值后，告警在一个调度周期内自动变为 `CLEARED`，并带恢复说明；把 `base-url` 改成错误地址，连续 3 次后出现「采集失败」告警，改回后自动恢复。

### 阶段 3：外部触发器（1 天）
1. 新增内部接口 `POST /api/internal/alerts/auto` + Token 校验 + 限流
2. 配 GitHub Secrets、workflow、Python 脚本
3. `workflow_dispatch` 手动跑通一次

**验收**：在 Actions 页面点 Run workflow，TriageDeck 列表出现 `alert_source = GITHUB_ACTION` 的告警；再跑一次，`action` 返回 `MERGED` 而不是新建。

### 阶段 4：增强（可选）
1. 空气质量规则
2. Kafka 解耦开关
3. 每日巡检报告 workflow
4. 告警趋势图表（按天统计各规则触发次数）
5. 接入 Spring AI：拿 `raw_payload` + 历史告警让模型生成「可能原因 + 处置建议」段落，写入告警的 `ai_analysis` 字段（明确标注为 AI 生成，不参与规则判断）

---

## 8. 已知坑位（开发时必须处理）

| 坑 | 处理方式 |
|---|---|
| 风速单位 km/h 与 m/s 混用 | 统一在 `WeatherObservation` 转换，只保留 m/s 一个字段对外 |
| 定时任务并发重入（上一轮没跑完下一轮开始） | 用 `@Scheduled` + 本地 `ReentrantLock.tryLock()`，或 Quartz 的 `@DisallowConcurrentExecution` |
| 外部接口 5xx 导致调度线程挂掉 | 全局 try-catch，异常只记录并计数，绝不抛出调度线程 |
| 告警刷屏 | 冷却期 + dedup_key 合并 + 恢复需连续 N 次满足 |
| GitHub cron 不准时 / 被跳过 | 不把它当主通道；关键采集放在服务内调度 |
| Cloudflare 拦截 POST | 在 Cloudflare 规则里放行 `/api/internal/*`，或用 WAF 例外；同时确认源站没被 403 |
| Token 泄漏 | 只放 GitHub Secrets 与服务器环境变量；接口日志脱敏，不打印完整 header |
| 时区错乱 | 所有时间统一用 `OffsetDateTime` 存 UTC，展示层转 `Asia/Shanghai`；`weather_snapshot.observed_at` 保留原始时区信息 |
| 演示时"没有告警"很尴尬 | 加一个 `simulate` 开关或"演习模式"按钮，手动注入一条假数据走完整链路，用于演示；但默认关闭，且列表标注为演习 |
| 免费 API 被滥用 | 每城市 30 分钟一次，最多 3 个城市；加本地缓存（同一 `observed_at` 不重复请求） |

---

## 9. 交付物清单（Agent 完成后应给出）

1. 变更文件列表与说明（按包/类组织）
2. 数据库迁移 SQL（Flyway/Liquibase，按项目现有方式）
3. `application.yml` 配置片段
4. `.github/workflows/weather-alert.yml` 与 `.github/scripts/weather_check.py`
5. 一份简短的 README 段落，说明如何本地验证（改阈值、等调度、看日志的关键日志行）
6. 自测记录：至少覆盖「正常触发」「重复合并」「冷却丢弃」「自动恢复」「采集失败」五个场景

---

## 10. 一句话总结给执行者

**把天气当成一个"永不缺席的监控指标源"：采集它、给它定阈值、让它走和手动告警完全一样的落库与展示链路，再给它加上去重、冷却、自动恢复，最后用 GitHub Actions 从外部再喂一路，证明这套告警系统不是摆设，而是真的在被数据驱动。**

---

## 附录 A：通用化扩展设计（可选演进，需结合当前代码现状评估）

> **定位说明（请 Agent 先读这一段）**
>
> 附录 A 描述的是"把单一天气采集升级成多数据源可插拔采集平台"的设计思路，**不是阶段 1 的强制要求**。
> 阶段 1 仍然按正文第 7 节执行：只做天气 + 少量内置规则，先把链路跑通。
> 本附录的作用是：当你在实现阶段 1 时，**顺手把抽象留在正确的位置**，避免后面接第二个数据源时大改。
> 请先评估现有代码，再决定采纳到哪一层，不要为了抽象而重写已有可用代码。

### A.1 要解决的真实痛点

接入第二、第三个数据源时，如果不做抽象，会出现重复劳动：

- 天气写一套 `if (temp > 35)`，股票又写一套 `if (change < -5)`，规则散落在多个类里；
- 每个数据源都在 `AlertService` 里插一段特殊逻辑；
- 前端每加一个数据源就要改一列，字段名开始污染告警表；
- 采集失败、去重、冷却要各自实现一遍。

目标不是"零代码接入万物"，而是：

> **稳定内核不动；可变部分尽量配置；实在复杂的，只改一个插件类。**

### A.2 先把"可变"和"不变"切清楚

| 层次 | 内容 | 改动频率 |
|---|---|---|
| **稳定内核** | 告警状态机、去重、冷却、连续命中、自动恢复、持久化、Redis 键、前端基础框架 | 几乎永不变 |
| **可变 · 采集** | 怎么拉数据、字段映射、单位换算、复杂计算 | 每个数据源一次 |
| **可变 · 规则** | 什么条件算异常、恢复条件、摘要文案 | 每个规则一次 |
| **可变 · 展示** | 列名别名、单位、扩展字段 | 每个数据源一次 |
| **可变 · 维度** | `tags`（地点、股票代码、域名） | 每个数据源一次 |

所以"每接一个服务要改三块"这个担心，准确说法是：

- **内核一次都不改**；
- **采集、规则、展示这三块要动，但动的方式可以不同**——填配置，或写一个适配器类。

### A.3 统一事件模型（所有数据源的公共语言）

所有采集器最终输出同一个结构，规则引擎只认它：

```json
{
  "sourceId": "weather:chengdu",
  "sourceType": "WEATHER",
  "eventTime": "2026-12-04T20:30:00+08:00",
  "metrics": {
    "temperature": 36.2,
    "humidity": 78,
    "windSpeedMs": 4.1,
    "rainNext6h": 0.0
  },
  "tags": {
    "location": "chengdu",
    "provider": "open-meteo"
  },
  "displayMeta": {
    "extraColumns": [
      { "key": "temperature", "label": "气温", "unit": "℃" },
      { "key": "humidity", "label": "湿度", "unit": "%" }
    ]
  },
  "rawPayload": { "…原始报文…" }
}
```

三条约定，写进代码注释也行：

1. `metrics` 里**只放可计算的数值**（数字或布尔），不放长文本。
2. `tags` 里放**维度**，用于组装 `dedupKey`、摘要模板、筛选。
3. `rawPayload` **只用于排查与详情展示**，规则绝不读它。

### A.4 采集层：两种实现，按数据源复杂度选

#### 路线 1 · 通用 HTTP 采集器（`GENERIC_HTTP`，纯配置）

适用：一个 REST 接口返回 JSON，字段规整，最多需要重命名或简单换算。

配置示例（存 `collector` 表 `params_json`，或 `application.yml` 起步）：

```yaml
collector:
  collectorId: stock-aapl
  type: GENERIC_HTTP
  enabled: true
  cron: "0 */5 * * * *"
  request:
    method: GET
    url: "https://api.example.com/quote?symbol=AAPL"
    timeoutMs: 8000
    retry: 2
    headers:
      Accept: application/json
  mapping:
    metrics:
      - from: "$.price"          # JsonPath
        to: "price"
        type: NUMBER
      - from: "$.changePercent"
        to: "changePercent"
        type: NUMBER
    tags:
      - from: "$.symbol"
        to: "symbol"
    eventTime:
      from: "$.timestamp"
      format: "yyyy-MM-dd'T'HH:mm:ssXXX"
  display:
    extraColumns:
      - { key: price, label: "价格", unit: "USD" }
      - { key: changePercent, label: "涨跌幅", unit: "%" }
```

这类数据源：**加一个采集配置 + 一条规则，代码零改动。**

#### 路线 2 · 定制适配器（`WeatherAdapter` / `CertAdapter` 等，写一个类）

适用：需要多接口合并、单位换算链、枚举解析、分页、签名鉴权、窗口聚合。

```java
public interface EventCollectorAdapter {
    SourceType sourceType();
    NormalizedEvent collect(CollectorConfig config) throws CollectException;
    void validate(CollectorConfig config);
    DisplayMeta defaultDisplayMeta();
}
```

注册用工厂 + Spring 注入，新增适配器不需要改任何调用方：

```java
@Component
public class CollectorAdapterRegistry {
    private final Map<SourceType, EventCollectorAdapter> map;
    public CollectorAdapterRegistry(List<EventCollectorAdapter> adapters) {
        this.map = adapters.stream().collect(Collectors.toMap(EventCollectorAdapter::sourceType, a -> a));
    }
}
```

**复杂度决定写法，不要用配置硬撑复杂逻辑。** JSONPath 里写不下"过去 6 小时降水求和"，就放进适配器算成 `rainNext6h` 一个新指标。

### A.5 规则层：只判断指标，不认识数据源

规则是一条配置记录，引擎负责求值：

```json
{
  "ruleCode": "STOCK_DROP",
  "sourceType": "STOCK",
  "condition": "metrics.changePercent < -5",
  "recoverCondition": "metrics.changePercent > -3",
  "consecutiveHits": 2,
  "recoverSuccess": 2,
  "cooldownMinutes": 60,
  "severity": "CRITICAL",
  "dedupTemplate": "STOCK:${tags.symbol}:${ruleCode}:${date}",
  "titleTemplate": "[${tags.symbol}] 股价快速下跌",
  "summaryTemplate": "当前跌幅 ${metrics.changePercent}%，价格 ${metrics.price}"
}
```

规则引擎伪代码：

```
for (rule : rules.where(sourceType == event.sourceType && enabled)) {
    if (evaluate(rule.condition, event)) {
        hitCounter.increment(rule, event)          // Redis
        if (counter >= rule.consecutiveHits) alertService.raiseAuto(rule, event);
    } else if (existsOpenAlert(rule, event)) {
        okCounter.increment(rule, event)
        if (okCounter >= rule.recoverSuccess) alertService.autoClear(rule, event);
    }
}
```

三种规则表达方式，**按能力逐步升级，不要一步到底**：

| 档位 | 写法 | 何时用 |
|---|---|---|
| 1 内置 Java 规则 | `TempHighRule implements AlertRule` | 阶段 1，最快跑通 |
| 2 结构化 JSON 条件 | `{"field":"metrics.temperature","op":"GT","value":35}` | 不想引入表达式引擎时的折中 |
| 3 表达式引擎 | Aviator / SpEL / QLExpress | 条件开始出现组合、取反、跨字段比较 |

引入表达式引擎时必须做：白名单变量（只允许 `metrics.*`、`tags.*`）、禁用方法调用与反射、执行超时。**不要让外部配置能执行任意代码。**

### A.6 展示层：三级覆盖，前端只写一次循环

前端固定骨架（告警 ID、来源、规则、状态、优先级、摘要、时间），扩展列靠 `displayMeta.extraColumns` 循环渲染。

优先级从低到高：

1. **适配器默认** `defaultDisplayMeta()` —— 天气适配器自带"气温/湿度/风速"；
2. **采集配置覆盖** `displayOverride` —— 同一适配器接不同城市时可改别名；
3. **规则模板** `titleTemplate / summaryTemplate` —— 控制这条告警的文案措辞。

好处：前端 `AlertTable` 组件永远只认 `displayMeta`，加数据源不改前端代码；但每类数据的语义差异又保留住了。

### A.7 能力边界（写清楚，避免过度设计）

| 能力 | 能否纯配置 | 说明 |
|---|---|---|
| REST JSON 拉取 + 字段改名 | ✅ 是 | `GENERIC_HTTP` |
| 单位换算（km/h → m/s） | ⚠️ 部分 | 单一线性换算可配置；多步链式放适配器 |
| 阈值 / 比较 / 简单与或 | ✅ 是 | 表达式或结构化条件 |
| 窗口聚合（6h 累计、滑动平均、波动率） | ❌ 否 | 放适配器算成新指标 |
| 证书解析、剩余天数 | ❌ 否 | 定制适配器 |
| 分页 / OAuth / 签名接口 | ❌ 否 | 定制适配器 |
| 前端扩展列与别名 | ✅ 是 | `displayMeta` |
| 去重 / 冷却 / 自动恢复 / 状态机 | ✅ 内核已有 | 所有数据源复用 |

一句话边界：**"取数和翻译"可以配置，"算数和解析"要写代码；"判断"尽量配置；"流转"永远复用内核。**

### A.8 渐进路线（每步都可停，不达标就回退）

| 步骤 | 做什么 | 验收 | 可回退点 |
|---|---|---|---|
| A-0 | 只抽出 `NormalizedEvent` + `EventCollectorAdapter` 接口，天气仍用原逻辑实现 | 天气告警行为不变 | 纯重构，随时可回退 |
| A-1 | `AlertService.raiseAuto` 入参从"天气对象"改成 `NormalizedEvent` | 五个场景（触发/合并/冷却/恢复/采集失败）全通过 | 接口层回退成本低 |
| A-2 | 加 `GENERIC_HTTP` 采集器 + 一个股票或汇率配置 | 只加配置就出现新来源告警 | 采集配置可禁用 |
| A-3 | 规则迁移到 `alert_rule` 表，条件用结构化 JSON 或表达式 | 改阈值不重启、不改代码 | 保留内置规则兜底 |
| A-4 | `POST /api/events/ingest` 推模式 | 外部 curl 一条事件即可生成告警 | 接口可关闭 |

**不要一次上 A-0 到 A-4。** 每步做完跑一次回归，再进下一步。

### A.9 留给 Agent 判断的问题（结合当前项目回答，不要默认全采纳）

1. 现有 `AlertService` 是否已经强耦合天气字段？如果耦合很轻，A-0/A-1 成本极低，建议做；如果耦合很重，先别动，阶段 1 用天气专用路径跑通。
2. 现有前端表格列是硬编码还是配置驱动？如果硬编码，先加 `displayMeta` 渲染逻辑，比改造规则引擎收益更高、风险更低。
3. 是否已经在用 Redis？如果已接入，冷却和连续计数直接放 Redis；如果没接，阶段 1 用数据库 + 唯一索引兜底，别为这个引入新依赖。
4. 规则表达式引擎要不要现在引入？**建议等出现第 3 个数据源、第 6 条以上规则时再上**，否则维护成本大于收益。
5. `GENERIC_HTTP` 采集器值不值得现在做？如果短期只接天气，先不做；如果明确要接股票/汇率（结构规整），值得，因为能直接证明"配置即接入"。
6. Kafka 是否用在采集链路上？**建议先不用**，直连 + 事务足够；等采集器变多、需要削峰或回放再引入。
7. 是否需要"演习模式"开关？演示时没有真实阈值触发会很尴尬，可加一个仅管理员可见的模拟注入入口，且列表明确标注。

### A.10 判断口诀（贴在代码目录的 README 里）

> **简单接口：只填配置。**
> **复杂转换：只写适配器。**
> **告警判断：尽量配置。**
> **告警流转：永远复用内核。**
> **前端展示：读元数据，不写死字段。**
> **每次只推进一格，跑通再往下。**

### A.11 最终形态（供参考，非当前目标）

```
外部数据源（天气 / 股票 / HTTP 探测 / 证书 / 自定义推送）
        │
        ├── GENERIC_HTTP 采集器（配置）
        └── 定制适配器（代码，仅复杂源）
        │
        ▼
NormalizedEvent（统一事件）
        │
        ▼
规则引擎（条件 + 恢复条件 + 连续命中 + 冷却）
        │
        ▼
告警内核（去重 / 生命周期 / Redis 状态 / 持久化）
        │
        ▼
前端（固定骨架 + displayMeta 动态列）
```

到这一步，"新增一个监控源"的工作量就从"改三处代码"压缩成"填三个配置，必要时加一个适配器类"。

> （注：部分内容由豆包 AI 生成）