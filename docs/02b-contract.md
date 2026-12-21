# 字段级契约 v1（02b-contract）

> 状态：v1.0 待评审。**凡涉及字段名、类型、可空、默认值、枚举值、错误码、状态码，一律以本文件为准。**
> 其他文档只引用小节号，不复制字段。改本文件 = 改契约：必须先有 ADR，再同步改 LLD，最后改代码。

## 0. 通用约定

### 0.1 ID、时间、时区

| 项 | 约定 |
|---|---|
| 主键 | `UUID`，列名 `id`，由应用生成（`UUID.randomUUID()`），DB 不装 `pgcrypto` |
| 时间列 | DB `timestamptz`；Java `Instant`；JSON 一律 ISO-8601 UTC，带 `Z`（`2026-11-23T02:00:00Z`） |
| 解析容忍 | 入参接受带偏移量的 ISO-8601，服务端统一转 UTC |
| 业务时区 | `app.business-zone=Asia/Shanghai`；只用于「昨天下午」这类自然语言解析与前端展示，**存储永远是 UTC**（ADR-0010） |
| 时钟偏移容忍 | `occurredAt` 允许比服务器时间晚 ≤ 5 分钟，无过去时间下限 |

### 0.2 分页与排序

| 项 | 约定 |
|---|---|
| 参数 | `page`（0 基，默认 0，负数 400）、`size`（默认 20，`>100` 按 100 返回**不报错**，`<1` 400） |
| 返回 | `{ "items": [], "total": 0, "page": 0, "size": 20 }`；`items` 永不为 null |
| 排序 | 全部服务端固定，不接受客户端 `sort`/`orderBy` 参数（出现即 400 `VALIDATION_FAILED`） |
| 列表排序 | 活动：`severity_rank DESC, last_seen_at DESC, id`；历史：`cleared_at DESC, id`；审计：`occurred_at DESC, id` |

### 0.3 错误响应 envelope

```json
{ "code": "ALREADY_CLEARED", "message": "告警已被清除", "traceId": "3f2a1c9e8b7d4a10" }
```

- 三条字段**永远存在**；`message` 为可读文案，不含堆栈/不变量/表名。
- `message` 跟随请求头 `Accept-Language`：`en` / `en-*` 返回英文，其余（含缺省）返回中文。
- 审计 CSV 的表头同样跟随 `Accept-Language`；CSV 数据行中的枚举值保持契约原值。
- `traceId` 来自请求头 `X-Trace-Id`（无则服务端生成），同时写入审计 `trace_id`。
- `Content-Type: application/json`；CSV 端点的错误也返回 JSON（`Accept` 冲突时仅此例外）。
- 401 由 `JsonAuthenticationEntryPoint` 输出；403 由 `JsonAccessDeniedHandler` 输出（并写审计）。

### 0.4 空值与集合

- 集合字段（`items` / `roles` / `permissions` / `evidenceEventIds`）一律空数组，不返回 `null`。
- 可空标量（`clearedReason` / `targetId` / `clientNet` / `sourceEventId`）返回 `null`，不返回 `""`。
- 请求体中的未知字段：**忽略**（不 400），但分页/排序类未知参数必须 400，防止「客户端以为生效了」。

### 0.5 命名与 DTO 约定

| 项 | 约定 |
|---|---|
| Java 包根 | `com.triagedeck.<module>.<layer>`，layer ∈ `api/service/domain/repo/config` |
| DTO | `record`，后缀 `Request` / `View` / `Detail`，放 `api` 包 |
| 实体 | JPA `@Entity`，放 `domain`，不直接序列化给前端 |
| JSON 命名 | camelCase；DB 命名 snake_case；两者显式映射（不用隐式策略猜测） |
| 枚举 JSON | 输出枚举名（`CRITICAL`），不做小写转换 |

### 0.6 配置键（唯一清单）

| 键 | 默认 | 说明 |
|---|---|---|
| `spring.security.oauth2.resourceserver.jwt.issuer-uri` | env `KEYCLOAK_ISSUER_URI` | 资源服务器校验 |
| `spring.datasource.url/username/password` | env | Postgres |
| `spring.flyway.enabled` | `true` | 迁移 |
| `spring.kafka.bootstrap-servers` | env | Kafka（自动配置，不手写 bean） |
| `app.kafka.dlt-suffix` | `.dlt` | DLT topic 后缀 |
| `app.kafka.topics.ingested` | `alert.ingested` | 入口 topic |
| `app.kafka.topics.cleared` | `alert.cleared` | 清除 topic |
| `app.business-zone` | `Asia/Shanghai` | NL 解析、展示与天气日报日界 |
| `app.audit.collect-interval` | `15s` | Keycloak 采集间隔 |
| `app.audit.collect-page-size` | `100` | 每页事件数 |
| `app.audit.collect-max-pages` | `5` | 单轮最多拉取页数（防积压） |
| `app.keycloak.admin.base-url` | `http://keycloak:8081` | Admin API |
| `app.keycloak.admin.realm` | `triagedeck` | realm |
| `app.keycloak.admin.client-id` | `triagedeck-audit-collector` | client_credentials |
| `app.keycloak.admin.client-secret` | env `KC_COLLECTOR_SECRET` | 只从环境读，不写默认值 |
| `app.ai.enabled` | `true` | 关闭后 `#8/#9` 返回 503 |
| `app.ai.mock` | `false` | 离线演示/单测用固定 JSON |
| `app.ai.base-url` / `app.ai.api-key` / `app.ai.model` | env | OpenAI 兼容端点 |
| `app.ai.timeout` | `60s` | 单次调用超时 |
| `app.ai.sse-timeout` | `120s` | SSE 总时长 |
| `app.ai.max-concurrent-briefings` | `8` | 并发简报上限（信号量） |
| `app.kafka.consumer.group.ingest` | `triagedeck-alert-ingest` | `alert.ingested` 消费组 |
| `app.kafka.consumer.group.notify` | `triagedeck-notify` | `alert.cleared` 消费组 |
| `app.security.test-endpoints` | `false` | `#12` 开关，prod 必须 false |
| `app.alert.ingress.mode` | `kafka` | 告警摄入入口模式：`kafka` 或 `redis` |
| `app.alert.redis.list-key` | `alert:ingested` | Redis 入口列名（仅 mode=redis 时生效） |
| `app.alert.redis.dedupe-ttl` | `300000` | Redis 短期去重键 TTL，毫秒（仅 mode=redis 时生效） |
| `app.kafka.topics.weather-observation` | `weather.observation` | 天气观测消息 topic |
| `app.kafka.consumer.group.weather` | `triagedeck-weather-ingest` | 天气观测消费组 |
| `app.weather.enabled` | `false` | 天气采集总开关，首期默认关，显式开启 |
| `app.weather.locations` | — | 地点列表，如 `chengdu,beijing`；各地点相互隔离，单地点失败不阻断其他 |
| `app.weather.coordinates` | `chengdu=30.5728,104.0668`；`beijing=39.9042,116.4074` | 城市 → `"纬度,经度"`；注册城市未显式提供坐标时使用，内置城市可用 `WEATHER_COORDINATES_CHENGDU` / `WEATHER_COORDINATES_BEIJING` 覆盖。格式非法或超出范围时启动失败 |
| `app.weather.rules-file` | `classpath:weather-alert-rules.json` | 天气分级 JSON 规则文件；可由 env `WEATHER_RULES_FILE` 覆盖。缺失/为空/不可读时回退内置默认值并尽力落盘，内容非法时启动失败（ADR-0020） |
| `app.weather.registry-file` | `file:./weather/weather-registry.json` | 城市注册表 JSON；可由 env `WEATHER_REGISTRY_FILE` 覆盖。不可写时退化为仅内存（ADR-0021） |
| `app.weather.poll-interval` | `300s` | 采集周期 |
| `app.weather.request-timeout` | `10s` | 供应商 HTTP 请求超时 |
| `app.weather.max-retries` | `2` | 有限重试次数 |
| `app.weather.collection-retention-days` | `7` | 天气观测快照保留天数 |
| `app.casbin.policy-dir` | 空（回退 classpath） | Casbin 外部配置目录（含 `model.conf`、`policy.csv`）；为空时使用 classpath 默认资源；非空时直接读取外部文件，修改后无需重启应用，调 `/api/admin/casbin/reload` 热加载。Compose 将宿主 `CASBIN_POLICY_HOST_DIR`（默认 `./security/src/main/resources/casbin`）只读挂载到容器 `/etc/triagedeck/casbin`；启用外部策略需将 `CASBIN_POLICY_DIR` 设为该容器路径 |
| `spring.kafka.listener.auto-startup` | `true` | env `SPRING_KAFKA_LISTENER_AUTO_STARTUP`。`mode=redis` 或不启动任何队列时必须为 `false`：`notify` 的 `@KafkaListener` 不受 ingress.mode 约束，无 broker 时会在启动阶段报 `No resolvable bootstrap urls given in bootstrap.servers` 并退出 |

## 1. 枚举与字典

### 1.1 Severity

| 枚举 | rank | 中文 | 备注 |
|---|---|---|---|
| `CRITICAL` | 4 | 严重 | |
| `HIGH` | 3 | 高 | |
| `MEDIUM` | 2 | 中 | 默认值（缺省时使用） |
| `LOW` | 1 | 低 | |
| `INFO` | 0 | 提示 | |

- **不接受** `WARN` / `CRIT` / `ERROR` / `warning` 等别名（400 `VALIDATION_FAILED`）。
- 合并规则：`max(rank(旧), rank(新))`，**只升不降**（ADR-0003）。

### 1.2 Outcome / ActorType

| 枚举 | 取值 |
|---|---|
| `Outcome` | `SUCCESS` / `DENIED` / `FAILED` |
| `ActorType` | `USER` / `SYSTEM` / `SERVICE` |

### 1.3 AuditAction / TargetType

| `AuditAction` | 含义 | `targetType` | `targetId` | 来源 |
|---|---|---|---|---|
| `LOGIN` | 登录成功 | `AUTH` | `null` | KEYCLOAK |
| `LOGOUT` | 登出 | `AUTH` | `null` | KEYCLOAK |
| `LOGIN_FAILED` | 登录失败 | `AUTH` | `null` | KEYCLOAK |
| `ALERT_CLEARED` | 清除告警 | `ALERT` | 告警 UUID | 切面 |
| `ACCESS_DENIED` | 越权被拒 | `ENDPOINT` | `obj:act`（如 `alert:clear`） | 403 handler |

`TargetType` 取值：`ALERT` / `AUTH` / `ENDPOINT`。新增动作必须先改本表。

### 1.4 审计来源 / Ingress / ClearMode / Channel

| 枚举 | 取值 | 用途 |
|---|---|---|
| `AuditSource` | `APP` / `KEYCLOAK` | `audit_event.source` |
| `Ingress` | `HTTP` / `KAFKA` | `alert_event.ingress` |
| `ClearMode` | `MANUAL` / `SYSTEM` | `alerts_history.clear_mode`（本期只产生 MANUAL） |
| `NotificationChannel` | `LOG` | `notification.channel`（二期扩展） |

### 1.5 fingerprint 规范

参与四段（顺序固定）：`source` → `type` → `resourceId` → `eventCode`。

规范化：

1. `null` → `""`；对每段 `strip()`（去首尾空白）。
2. `toLowerCase(Locale.ROOT)`。
3. 四段用 `\u001F`（Unit Separator）连接，得到 `material`。
4. `sha256(material)` → 64 位小写 hex，写入 `fingerprint char(64)`。

示例：`source=" Payment-API "`, `type="5xx"`, `resourceId="pay-01"`, `eventCode=null`
→ material = `payment-api\u001F5xx\u001fpay-01\u001F`
→ fingerprint = 该串的 SHA-256。

约束：

- 客户端传来的 `fingerprint` **一律忽略**（请求体不接受该字段，传了也丢弃）。
- `message`、`occurredAt`、`severity`、`payload` **不参与**。
- 规范化必须纯函数、无 IO，单测覆盖：大小写、首尾空格、`null` 与 `""` 等价、四段顺序不可交换。

### 1.6 字段限制表

| 字段 | 限制 | 越界行为 |
|---|---|---|
| `source` / `type` / `resourceId` | 必填；strip 后 1..128 | 400 `VALIDATION_FAILED` |
| `eventCode` | 可选；strip 后 0..128 | 400（若 >128） |
| `severity` | 必填；`1.1` 五值之一 | 400 |
| `message` | 必填；strip 后 1..4000 | 400 |
| `occurredAt` | 必填；允许比服务器时间晚 ≤ 5 分钟；无过去时间下限 | 400 |
| `payload` | 可选；JSON **对象**；序列化后 ≤ 64KB；不存非对象类型 | 400 |
| `clearedReason` | 可选；0..500 | 400 |
| `keyword`（查询） | 可选；0..100 | 400 |
| `actor` / `clearedBy`（查询入参） | 可选；1..128 | 400 |
| AI `question` | 必填；1..500 | 400 |
| 查询时间范围 | `from ≤ to`；`to - from ≤ 90 天`；审计查询 `from` 必填 | 400 |
| `size` | 1..100（>100 夹取） | 见 `0.2` |
| `limit`（AI 查询返回条数） | 1..50，默认 20 | 400 |
| 导出最大行数 | 50000 | 422 `EXPORT_TOO_LARGE` |
| 留言 `content` | 必填；strip 后 1..1000 字符 | 400 `VALIDATION_FAILED` |
| 学习档案 `displayName` | 必填；strip 后 1..128 | 400 `VALIDATION_FAILED` |
| 学习档案 `role` | 必填；`PARENT` / `TEACHER` / `STUDENT` | 400 `VALIDATION_FAILED` |
| 孩子 `name` | 必填；strip 后 1..64 | 400 `VALIDATION_FAILED` |
| 孩子年级 `grade` / `subject` | 必填；1..16 / 1..32 | 400 `VALIDATION_FAILED` |
| 试卷图片 | 仅 `image/jpeg`、`image/png`、`image/webp`；单张 ≤8MB；每任务 ≤14 张 | 400 `VALIDATION_FAILED` |
| 标注框 | `x,y ≥ 0`、`w,h > 0`、`x+w ≤ 1`、`y+h ≤ 1`（相对图片宽高的归一化值） | 400 `VALIDATION_FAILED` |
| 标注 `label` | 必填；strip 后 1..200 | 400 `VALIDATION_FAILED` |
| 标注 `errorType` | 可选；`计算错误` / `概念错误` / `审题错误` / `书写错误` / `其他`，缺省归为 `其他` | 自动归一 |
| 标注 `questionType` | 可选；`选择` / `填空` / `计算` / `解答` / `阅读` / `写作` / `听力` / `实验` / `其他` / `未分类`，缺省 `未分类`（ADR-0050） | 自动归一 |
| 标注 `status` | 可选；`WRONG` / `CORRECT` / `UNSURE`，新增缺省 `WRONG`，修改缺省保留原值（ADR-0052） | 自动归一 |
| 任务 `examDate` | 可选 ISO-8601 日期（做题日期），缺省当天（ADR-0052） | — |
| 任务 `unitNo` | 可选（前端必选，含「未知」=null）；整数 1..99（ADR-0050） | 400 `VALIDATION_FAILED` |
| 任务 `unitLabel` | 可选；strip 后 0..32，仅在 `unitNo` 为空时生效（期中/期末/自定义文本）；为空=未知（ADR-0051） | 400 `VALIDATION_FAILED` |
| 教材导入请求体 | ≤8MB（`app.learn.max-textbook-bytes`，按**实际读取字节数**计数，chunked 无效绕过）；单条切片 ≤2000 字（默认 500 字，超出按段落优先切分） | 400（超限）/ 自动切分 |
| 教材章节 `content` | ≤20000 字（ADR-0039）；入库时按 `app.learn.max-chunk-chars`（默认 500）切成切片 | 400 `VALIDATION_FAILED` |
| 教材章节 `pageFrom/pageTo` | 可选正整数，`pageFrom ≤ pageTo`；只在来源带页码（MinerU JSON）时有值（ADR-0045） | 400 `VALIDATION_FAILED` |
| 教材知识点 `code` | 同一章节内重复 → **后者覆盖**（不再触发唯一索引 500） | 自动去重 |
| 教材文档上传 | 主文件 `.json`（MinerU `pdf_info` / `pages` / `content_list` 三种形状）/ `.docx` / `.pdf`；单文件 ≤100MB（`app.learn.max-document-bytes`，ADR-0041）；超限 400；nginx 120m | 400 `VALIDATION_FAILED` |
| 教材校对参考 | 可选 `.md`（MinerU 导出），≤8MB（`app.learn.max-reference-bytes`）；**只用于预览与标题集合比对，不参与建库**（ADR-0045 / ADR-0046）。比对对象是归一化前的 JSON 标题序列，用于确认两份文件同源 | 400 `VALIDATION_FAILED` |
| 教材结构归一 | 中文：单元 → 课文 → 栏目，`…二首/二则` 下的短标题为三级，`后记/附录/索引` 为根（ADR-0046 §2）；英语：`UNIT n` / `Starter Unit n` / 单元扉页（`In this unit, you will`）/ 附录为一级、短小节为二级，练习题与词表并入正文（ADR-0046 §3、ADR-0047） | 不合法标题降级并计入 `stats` |
| 教材单元编号 | 扉页标题自带 `UNIT n` 的用原文；没有编号的按扉页顺序补（`We're Family!` 夹在 UNIT 1/3 之间 → `UNIT 2`），并在 `warnings` 写明「已按扉页顺序补全单元编号」（ADR-0047） | 草稿 `warnings` |
| 教材结构缺口 | 英语单元编号仍不连续时，草稿 `warnings` 给出页码窗口（`第 N 页之后、第 M 页之前没有标题`），提示重新导出保留标题，或在下方的草稿文本框里手工补一个 `UNIT k …` 章节后重新导入（ADR-0047） | 草稿 `warnings` |
| 章节自动定位 | 相似度低于 `app.learn.recall-min-score`（默认 0.15）时不挂章节，不再「匹配不到也硬挂」（ADR-0045） | `chapter_id` 为 null |
| 教材文档解析 | pdf ≤1500 页（`app.learn.max-parse-pages`）；docx 正文 ≤800 万字；超出任务 `FAILED` 并给出拆分提示 | 任务 `FAILED` |
| 教材扫描件 | 按页判定：没有文字层（<20 字）且含位图的页交给视觉模型 OCR；单本 ≤300 页（`app.learn.max-ocr-pages`），超出任务 `FAILED` 并提示拆分（ADR-0042） | 任务 `FAILED` |
| 教材 OCR | `app.learn.ocr-dpi`（默认 150）、`app.learn.ocr-concurrency`（默认 3）；未配置 `AI_VISION_MODEL` 时扫描件任务 `FAILED` 并提示配置 | 任务 `FAILED` / 草稿 warnings |
| 阶段汇总时间窗 | `from ≤ to` 且跨度 ≤366 天 | 400 `VALIDATION_FAILED` |
| 任务图片名 | 去掉路径分隔符与控制字符，最长 200 | 自动清洗 |

### 1.7 学习中心字典

**任务状态**（`learn_upload_task.status`）：

| 状态 | 含义 | 允许的下一步 |
|---|---|---|
| `PENDING` | 已建任务/图片有变更，等待分析 | `ANALYZING` |
| `ANALYZING` | 视觉模型识别中（`progress` 0..100） | `ANALYZED` / `FAILED` |
| `ANALYZED` | 标注已产出，可编辑、可总结 | `SUMMARIZED` / `ANALYZING` |
| `SUMMARIZED` | 已生成单任务总结 | — |
| `FAILED` | 分析失败（含服务重启中断） | `ANALYZING` |

- 上传/删除图片会把任务重置为 `PENDING`（已有标注结果不再代表当前图片）。
- 服务启动时把停留超过 `app.learn.stale-analysis-after`（默认 15 分钟）的 `ANALYZING` 置为 `FAILED`。

**其它字典**：

| 字典 | 取值 |
|---|---|
| `LearnerRole`（档案自述身份） | `PARENT`、`TEACHER`、`STUDENT` |
| `AnnotationSource` | `MODEL`（模型识别）、`MANUAL`（用户新增或修改后） |
| `QuestionType`（答题题型） | `选择`、`填空`、`计算`、`解答`、`阅读`、`写作`、`听力`、`实验`、`其他`、`未分类` |
| `AnnotationStatus`（题目状态） | `WRONG`（错题）、`CORRECT`（正确题块，默认不显示）、`UNSURE`（待确认） |
| `TextbookSource` | `BUILTIN`（随镜像发布的示例教材）、`UPLOADED`（管理员导入） |
| `LearnTextbookJobStatus`（教材解析任务） | `PENDING`（已落盘待解析）、`PARSING`（解析中，`progress` 0..99）、`READY`（草稿可校对）、`FAILED`（原因在 `message`） |
| 任务标题 | 可选；缺省 `作业 <业务日期>`；最大 200 |

## 2. 表结构逐列

> 10 张表（含 V2 天气观测、V3 站点访问计数、V4 留言板）。SQL 唯一副本：`app/src/main/resources/db/migration/V1__init.sql`（由本节逐列生成），后续迁移 `V2…V4` 同理。
> 不使用任何 Postgres 扩展；所有约束在 DDL 内显式命名（`ck_*` / `uq_*` / `idx_*`）。

### 2.1 `alerts_active`（活动告警，聚合体）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `fingerprint` | `char(64)` | 否 | — | `uq_alerts_active_fingerprint`，见 §1.5 |
| `source` | `varchar(128)` | 否 | — | 来源系统 |
| `type` | `varchar(128)` | 否 | — | 故障类型 |
| `resource_id` | `varchar(128)` | 否 | — | 资源标识 |
| `event_code` | `varchar(128)` | 否 | `''` | **归一化空串**，不存 NULL（否则唯一性失效） |
| `severity` | `varchar(16)` | 否 | `'MEDIUM'` | `ck_alerts_active_severity` |
| `severity_rank` | `smallint` | 否 | 生成列 | `GENERATED ALWAYS AS (CASE severity ... END) STORED` |
| `message` | `text` | 否 | — | `ck_alerts_active_message_len` ≤4000 |
| `first_seen_at` | `timestamptz` | 否 | — | 首次上报 |
| `last_seen_at` | `timestamptz` | 否 | — | 最近上报（只前进） |
| `occurrence_count` | `integer` | 否 | `1` | `ck_alerts_active_count` ≥1 |
| `latest_payload` | `jsonb` | 否 | `'{}'` | 最新一条原始 payload |
| `latest_event_id` | `uuid` | 否 | — | 指向 `alert_event.id`（同事务写入） |
| `created_at` | `timestamptz` | 否 | `now()` | |
| `updated_at` | `timestamptz` | 否 | `now()` | upsert 时刷新 |

索引：

| 名称 | 列 | 用途 |
|---|---|---|
| `uq_alerts_active_fingerprint` | `(fingerprint)` UNIQUE | 去重兜底（I-D2） |
| `idx_alerts_active_sort` | `(severity_rank DESC, last_seen_at DESC, id)` | 默认列表排序 |
| `idx_alerts_active_source` | `(source, last_seen_at DESC)` | 按来源筛选 |
| `idx_alerts_active_lastseen` | `(last_seen_at DESC)` | 时间范围筛选 |

### 2.2 `alerts_history`（历史告警）

列 = `alerts_active` 全部列（`severity_rank` 同为生成列），另加：

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `cleared_at` | `timestamptz` | 否 | — | 清除时间 |
| `cleared_by` | `varchar(128)` | 否 | — | 用户名；系统为 `system` |
| `cleared_reason` | `varchar(500)` | 是 | `null` | `ck_alerts_history_reason_len` ≤500 |
| `clear_mode` | `varchar(16)` | 否 | `'MANUAL'` | `ck_alerts_history_mode` ∈ {MANUAL,SYSTEM} |

索引：

| 名称 | 列 | 用途 |
|---|---|---|
| `pk_alerts_history` | `(id)` | 主键（幂等靠它，I-M3） |
| `idx_alerts_history_cleared` | `(cleared_at DESC, id)` | 默认倒序与分页 |
| `idx_alerts_history_cleared_by` | `(cleared_by, cleared_at DESC)` | 按处理人筛选 |
| `idx_alerts_history_source` | `(source, cleared_at DESC)` | 按来源筛选 |
| `idx_alerts_history_fingerprint` | `(fingerprint)` | 复盘同故障历史 |

> 关键字搜索：本期用 `message ILIKE '%kw%'`（10 万行实测；若 >1s 再评估 `pg_trgm`，属 DDL 变更需 ADR）。

### 2.3 `alert_event`（每次上报原文，证据链）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK；AI 证据引用它 |
| `alert_id` | `uuid` | 否 | — | 所属告警（不设 FK：告警会在两张表间移动） |
| `occurred_at` | `timestamptz` | 否 | — | 上报方声明的时间 |
| `received_at` | `timestamptz` | 否 | `now()` | 服务端接收时间 |
| `severity` | `varchar(16)` | 否 | — | 本次上报的级别（未合并前） |
| `message` | `text` | 否 | — | 本次上报描述 |
| `payload` | `jsonb` | 否 | `'{}'` | 本次原始 payload |
| `ingress` | `varchar(8)` | 否 | — | `ck_alert_event_ingress` ∈ {HTTP,KAFKA} |

索引：`idx_alert_event_alert (alert_id, occurred_at DESC, id)`、`idx_alert_event_received (received_at)`。

保留策略：每次写入后，同事务裁剪——同一 `alert_id` 只保留最近 **50** 条（按 `occurred_at DESC, id DESC`）。理由：AI/详情只需可点开的近因事件，避免无界增长。

### 2.4 `audit_event`（审计事实表）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `occurred_at` | `timestamptz` | 否 | — | 业务发生时间（混排排序键） |
| `recorded_at` | `timestamptz` | 否 | `now()` | 落库时间（排查延迟用） |
| `actor` | `varchar(128)` | 否 | — | 用户名；系统为 `system`；服务为 client_id |
| `actor_type` | `varchar(16)` | 否 | — | `ck_audit_event_actor_type` ∈ {USER,SYSTEM,SERVICE} |
| `action` | `varchar(32)` | 否 | — | `ck_audit_event_action`，见 §1.3 |
| `target_type` | `varchar(16)` | 否 | — | `ck_audit_event_target_type` ∈ {ALERT,AUTH,ENDPOINT} |
| `target_id` | `varchar(128)` | 是 | `null` | 告警 UUID / `obj:act` |
| `outcome` | `varchar(16)` | 否 | — | `ck_audit_event_outcome` ∈ {SUCCESS,DENIED,FAILED} |
| `source` | `varchar(16)` | 否 | — | `ck_audit_event_source` ∈ {APP,KEYCLOAK} |
| `source_event_id` | `varchar(128)` | 是 | `null` | Keycloak 事件 id；`uq_audit_event_source_event`（部分唯一，WHERE not null） |
| `client_net` | `varchar(64)` | 是 | `null` | 脱敏网段，见 §6.2 |
| `trace_id` | `varchar(64)` | 是 | `null` | 与响应 envelope 的 `traceId` 一致 |
| `detail` | `jsonb` | 否 | `'{}'` | 白名单字段，见 §6.1 |

索引：

| 名称 | 列 | 用途 |
|---|---|---|
| `idx_audit_event_time` | `(occurred_at DESC, id)` | 默认倒序 / 时间范围（NFR-04） |
| `idx_audit_event_actor` | `(actor, occurred_at DESC)` | 按人筛选 |
| `idx_audit_event_action` | `(action, occurred_at DESC)` | 按动作筛选 |
| `idx_audit_event_outcome` | `(outcome, occurred_at DESC)` | 按结果筛选 |
| `uq_audit_event_source_event` | `(source_event_id) WHERE source_event_id IS NOT NULL` | 采集幂等（I-C3） |

### 2.5 `processed_event`（Kafka 消费幂等）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `consumer_group` | `varchar(128)` | 否 | — | 消费组 |
| `topic` | `varchar(255)` | 否 | — | topic |
| `partition_no` | `integer` | 否 | — | 分区号（避免与 `partition` 关键字冲突） |
| `record_offset` | `bigint` | 否 | — | 偏移（避免与 `offset` 关键字冲突） |
| `processed_at` | `timestamptz` | 否 | `now()` | |

主键：`pk_processed_event (consumer_group, topic, partition_no, record_offset)`。
清理：本期不清理（演示数据量小）；二期按 `processed_at` 归档。

### 2.6 `keycloak_cursor`（采集游标）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `varchar(64)` | 否 | — | 固定 `realm-events` |
| `last_event_time` | `bigint` | 否 | `0` | epoch millis |
| `last_event_id` | `varchar(128)` | 是 | `null` | 同毫秒事件的辅助游标 |
| `updated_at` | `timestamptz` | 否 | `now()` | |

### 2.7 `notification`（下游通知落点）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `alert_id` | `uuid` | 否 | — | 来源告警 |
| `channel` | `varchar(16)` | 否 | `'LOG'` | `ck_notification_channel` |
| `payload` | `jsonb` | 否 | `'{}'` | 通知内容（清除事件副本） |
| `created_at` | `timestamptz` | 否 | `now()` | |

索引：`idx_notification_alert (alert_id)`、`idx_notification_created (created_at DESC)`。

### 2.8 `weather_observation`（天气观测快照与 collectionId 幂等）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `collection_id` | `varchar(128)` | 否 | — | `uq_weather_observation_collection_id`，采集器生成的唯一轮次标识 |
| `source` | `varchar(128)` | 否 | — | 供应商标识，如 `OPEN_METEO` |
| `location_key` | `varchar(128)` | 否 | — | 稳定地点 key，如 `chengdu` |
| `observed_at` | `timestamptz` | 否 | — | 供应商声明的观测时间（UTC） |
| `collected_at` | `timestamptz` | 否 | `now()` | 采集/发布时间（UTC） |
| `payload` | `jsonb` | 否 | `'{}'` | 有界观测快照，≤ 64KB |
| `created_at` | `timestamptz` | 否 | `now()` | |

索引：

| 名称 | 列 | 用途 |
|---|---|---|
| `uq_weather_observation_collection_id` | `(collection_id)` UNIQUE | collectionId 逻辑幂等 |
| `idx_weather_observation_location` | `(location_key, observed_at DESC)` | 按地点查询近期观测 |

保留策略：每 `app.weather.collection-retention-days`（默认 7 天）按 `collected_at` 裁剪，二期可细化；幂等台账保留时间至少覆盖 Kafka topic 保留期与回放窗口。

### 2.9 城市注册表（本地 JSON，非数据库表）

`app.weather.registry-file` 保存运行时添加的城市，格式：

```json
{ "locations": { "chengdu": { "latitude": 30.5728, "longitude": 104.0668 }, "shanghai": {} } }
```

- 注册表为空时，采集回退 `app.weather.locations`（静态配置）。
- 删除城市只移除注册项：后续采集不再包含该城市，**不删除**已有告警；当日告警仍由零点过期任务清理。
- 文件不可写或路径只读时仅更新内存并记录告警日志，重启后丢失（ADR-0021）。

### 2.10 `site_visit`（官网访问计数，日聚合）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `visit_date` | `date` | 否 | — | 业务日期（`app.business-zone`），PK |
| `visits` | `bigint` | 否 | `0` | `ck_site_visit_visits_non_negative` ≥0 |
| `updated_at` | `timestamptz` | 否 | `now()` | 最近一次自增时间 |

主键：`pk_site_visit (visit_date)`。写入固定为 `insert ... on conflict (visit_date) do update set visits = site_visit.visits + 1`；累计值为 `sum(visits)`。不建逐条访问明细（ADR-0034）。

### 2.11 `guestbook_message`（留言，只增不改）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `author` | `varchar(128)` | 否 | — | JWT `preferred_username` |
| `author_subject` | `varchar(128)` | 否 | — | JWT `sub`，区分同名用户 |
| `content` | `varchar(1000)` | 否 | — | `ck_guestbook_message_content_len`，strip 后 1..1000 |
| `created_at` | `timestamptz` | 否 | `now()` | 写入时间 |

索引：`idx_guestbook_message_created (created_at DESC, id)`（管理员分页倒序）。不建用户外键、不存 IP/UA（ADR-0035）。

### 2.12 `learn_profile`（学习中心档案）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `subject` | `varchar(128)` | 否 | — | JWT `sub`，PK |
| `display_name` | `varchar(128)` | 否 | — | 自述昵称 |
| `role` | `varchar(16)` | 否 | — | `ck_learn_profile_role`：PARENT/TEACHER/STUDENT |
| `created_at` | `timestamptz` | 否 | `now()` | — |
| `updated_at` | `timestamptz` | 否 | `now()` | 每次保存更新 |

主键 `pk_learn_profile (subject)`。身份与业务角色仍来自 Keycloak，本表只存自述信息（ADR-0037 §1）。

### 2.13 `learn_child`（孩子）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `owner_subject` | `varchar(128)` | 否 | — | 归属用户的 JWT `sub` |
| `name` | `varchar(64)` | 否 | — | `ck_learn_child_name` 1..64 |
| `created_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_child_owner (owner_subject, created_at)`；删除孩子级联删除年级、任务、标注与总结。

### 2.14 `learn_child_grade`（孩子的年级/教材绑定）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `child_id` | `uuid` | 否 | — | → `learn_child`，级联删除 |
| `grade` | `varchar(16)` | 否 | — | 如 `三年级上` / `七年级下`（不带学期写法兼容旧数据；ADR-0067） |
| `subject` | `varchar(32)` | 否 | — | 如 `数学` |
| `publisher` | `varchar(64)` | 否 | `''` | 教材出版社 |
| `edition` | `varchar(32)` | 否 | `''` | 教材版本 |
| `effective` | `boolean` | 否 | `false` | 同一孩子同时只有一个 true |
| `created_at` | `timestamptz` | 否 | `now()` | — |

唯一索引：`uq_learn_child_grade_effective_subject (child_id, subject) WHERE effective`（每个孩子每个学科唯一生效年级，V16/ADR-0067）、`uq_learn_child_grade_key (child_id, grade, subject, publisher, edition)`。

### 2.15 `learn_textbook`（教材元数据）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `subject` / `grade` | `varchar(32)` / `varchar(16)` | 否 | — | 学科、年级 |
| `publisher` / `edition` | `varchar(64)` / `varchar(32)` | 否 | `''` | 版本标识 |
| `title` | `varchar(200)` | 否 | — | 展示名 |
| `source` | `varchar(16)` | 否 | — | `ck_learn_textbook_source`：BUILTIN/UPLOADED |
| `created_by` | `varchar(128)` | 否 | `''` | 导入者 subject（内置为 `system`） |
| `created_at` | `timestamptz` | 否 | `now()` | — |

唯一索引 `uq_learn_textbook_key (subject, grade, publisher, edition)`。

### 2.16 `learn_textbook_chapter`（章节树）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `textbook_id` | `uuid` | 否 | — | → `learn_textbook`，级联删除 |
| `parent_id` | `uuid` | 是 | — | 自引用，级联删除 |
| `ordinal` | `int` | 否 | `0` | 同级顺序 |
| `title` | `varchar(200)` | 否 | — | 章节标题 |
| `path` | `varchar(500)` | 否 | — | 物化路径，如 `第一单元 小数乘法 / 1.1 小数乘整数` |
| `page_from` / `page_to` | `int` | 是 | — | 章节起止页（1 起）；`ck_learn_chapter_pages` 保证不倒置；来源无页码时为 null（ADR-0045 §5） |
| `created_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_chapter_textbook (textbook_id, ordinal)`。

章节视图另带 `charCount`（本章切片总字数）、`preview`（首个切片前 120 字）与 `content`（本章完整正文，按切片顺序拼回并去掉「章节：<path>」前缀），用于确认正文确实入库并完整展示（ADR-0045 §4 / ADR-0076）。

### 2.17 `learn_knowledge_point`（知识点）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `chapter_id` | `uuid` | 否 | — | → 章节，级联删除 |
| `code` | `varchar(64)` | 否 | — | 教材内编码 |
| `name` | `varchar(200)` | 否 | — | 知识点名 |
| `description` | `varchar(1000)` | 否 | `''` | 说明 |

唯一索引 `uq_learn_knowledge_point_code (chapter_id, code)`。

### 2.18 `learn_textbook_chunk`（RAG 切片）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `textbook_id` / `chapter_id` | `uuid` | 否 | — | 级联删除 |
| `knowledge_point_id` | `uuid` | 是 | — | `on delete set null` |
| `ordinal` | `int` | 否 | `0` | 章节内顺序 |
| `content` | `text` | 否 | — | 切片原文或合成说明 |
| `char_count` | `int` | 否 | — | `ck_learn_textbook_chunk_len` 1..2000 |

索引：`idx_learn_chunk_textbook (textbook_id)`、`idx_learn_chunk_trgm USING gin (content gin_trgm_ops)`。
检索用 `similarity(content, :q)` 加关键词命中加权排序，不引入 pgvector（ADR-0037 §2）。

### 2.19 `learn_upload_task`（上传/分析任务）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `owner_subject` | `varchar(128)` | 否 | — | 归属用户 |
| `child_id` | `uuid` | 否 | — | → `learn_child`，级联删除 |
| `grade_id` | `uuid` | 是 | — | → `learn_child_grade`，`on delete set null` |
| `unit_no` | `smallint` | 是 | — | 单元/UNIT 编号 1..99；null 表示未选编号单元（V8，ADR-0050） |
| `unit_label` | `varchar(64)` | 否 | `''` | 期中/期末/自定义文本，最多 32 字；与 `unit_no` 都为空=未知（V9，ADR-0051） |
| `exam_date` | `date` | 否 | `current_date` | 做题日期（V10，ADR-0052） |
| `title` | `varchar(200)` | 否 | `''` | 展示名 |
| `status` | `varchar(16)` | 否 | — | 见 §1.7 |
| `progress` | `int` | 否 | `0` | `ck_learn_upload_task_progress` 0..100 |
| `image_count` | `int` | 否 | `0` | 冗余计数，便于限额判断 |
| `analysis_count` | `int` | 否 | `0` | 整任务识别次数（初始+最多一次重识别，V12/ADR-0056） |
| `error_message` | `varchar(500)` | 否 | `''` | 失败原因（不含图片内容） |
| `created_at` / `updated_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_upload_task_owner (owner_subject, created_at DESC)`。

### 2.20 `learn_task_image`（任务图片）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `task_id` | `uuid` | 否 | — | 级联删除 |
| `ordinal` | `int` | 否 | — | 任务内顺序，唯一 |
| `file_name` | `varchar(200)` | 否 | — | 客户端文件名（已清洗） |
| `content_type` | `varchar(64)` | 否 | — | jpeg/png/webp |
| `byte_size` | `bigint` | 否 | — | >0 |
| `storage_path` | `varchar(500)` | 否 | — | 相对 `app.learn.upload-dir` 的路径，不对外 |
| `analyzed_at` | `timestamptz` | 是 | — | 该页是否已识别（V12/ADR-0056） |
| `ocr_raw_text` | `text` | 否 | `''` | 最近一次 OCR 原始文本（前 20000 字，V11 / ADR-0054） |
| `ocr_marker_count` | `int` | 否 | `0` | OCR 坐标标记数（`<｜box｜>` 数量） |
| `ocr_block_count` | `int` | 否 | `0` | 解析出的 OCR 文本块数 |
| `ocr_dropped_count` | `int` | 否 | `0` | 各阶段丢弃数（解析未匹配 + 分组非法/截断） |
| `ocr_group_count` | `int` | 否 | `0` | 分组后的题块数 |
| `candidate_count` | `int` | 否 | `0` | 该图最终候选标注数 |
| `red_cluster_count` | `int` | 否 | `0` | 旧红迹簇数（ADR-0069 红迹兜底已移除，保留列兼容） |
| `ocr_blocks_json` | `text` | 否 | `[]` | OCR 块坐标 JSON（x/y/w/h/text/type；V19/ADR-0082 起保留全部类型含 image/page_number/table） |
| `red_clusters_json` | `text` | 否 | `[]` | 旧红迹簇坐标 JSON（已不再写入） |
| `pipeline_note` | `varchar(500)` | 否 | `''` | 管线备注（如 ocr-empty;red-fallback;truncated=N） |
| `created_at` | `timestamptz` | 否 | `now()` | — |

唯一索引 `uq_learn_task_image_ordinal (task_id, ordinal)`。图片二进制不在数据库里（ADR-0037 §5）。
V11 诊断列由识别流程每图必写，仅用于排查 OCR/解析/分组/红迹/落库各层数量，不参与业务判定。

### 2.21 `learn_annotation`（错题标注）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `task_id` / `image_id` | `uuid` | 否 | — | 级联删除 |
| `x` / `y` / `w` / `h` | `numeric(6,5)` | 否 | — | 归一化坐标，`ck_learn_annotation_box` 约束在 0..1 内 |
| `label` | `varchar(200)` | 否 | — | 错题描述 |
| `error_type` | `varchar(32)` | 否 | `''` | 见 §1.6 |
| `question_type` | `varchar(32)` | 否 | `'未分类'` | 题型字典见 §1.7（V8，ADR-0050） |
| `status` | `varchar(16)` | 否 | `'WRONG'` | 题目状态 `WRONG/CORRECT/UNSURE/DELETED`（V10/V13，ADR-0052/ADR-0057）；ADR-0073 #128 起删除标记框改为 `CORRECT`，V17 将历史 `DELETED` 回填为 `CORRECT` |
| `stem` | `varchar(500)` | 否 | `''` | 视觉模型抽出的题干；匹配教材时优先于 `label`（ADR-0045） |
| `question_text` | `text` | 否 | `''` | OCR 完整题目原文（含选项），错题集展示/打印用；V15/ADR-0062，旧数据空时按 OCR 诊断回推 |
| `edited_question_text` | `text` | 否 | `''` | 题目修改版本；多次编辑覆盖此字段，原始 `question_text` 保留（V17，ADR-0074 #142） |
| `active_version` | `varchar(16)` | 否 | `'ORIGINAL'` | 当前展示版本 `ORIGINAL/EDITED`（V17，ADR-0074 #142） |
| `merged_into` | `uuid` | 是 | — | 多题合并后的主题目 id；源题目保留，`on delete set null`（V17，ADR-0074 #142） |
| `sort_order` | `int` | 是 | — | 题集拖拽排序序号；为空按图片顺序与坐标自然排序（V17，ADR-0074 #142） |
| `box_edited` | `boolean` | 否 | `false` | 标记框是否被手动调整过（V18，ADR-0078 #149）；保存修改时坐标变化置 true，OCR 重新识别成功后清 false |
| `chapter_id` | `uuid` | 是 | — | `on delete set null` |
| `knowledge_point_id` | `uuid` | 是 | — | `on delete set null` |
| `confidence` | `numeric(4,3)` | 否 | `0` | 0..1，手工标注为 1 |
| `source` | `varchar(8)` | 否 | — | MODEL / MANUAL（最近编辑来源） |
| `auto_status` | `varchar(16)` | 是 | — | 模型原始判定 WRONG/CORRECT，手工新增 null（V12/ADR-0056） |
| `created_at` / `updated_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_annotation_task (task_id)`、`idx_learn_annotation_image (image_id)`。

### 2.21a `learn_exam_document`（结构化试卷文档，V19 / ADR-0082）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `task_id` | `uuid` | 否 | — | 级联删除 |
| `image_id` | `uuid` | 否 | — | 级联删除，唯一 (task_id, image_id) |
| `document_json` | `text` | 否 | — | `ExamDocument` JSON（页 → 部分/大题 → 资料 → 小题 → 块；含 `removedIds` 全题集移除项，ADR-0085；section 含 id/kind/partTitle/pageStart/pageEnd，ADR-0088；block 含 originalText/inline，ADR-0089；含 statusOverrides 人工改判覆盖层，ADR-0091；含 handwritingRestoredIds 去手写保留原文块，ADR-0095） |
| `created_at` / `updated_at` | `timestamptz` | 否 | `now()` | — |

### 2.21b `learn_exam_asset`（OCR 图片裁剪资产，V19 / ADR-0082）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `task_id` / `image_id` | `uuid` | 否 | — | 级联删除 |
| `storage_path` | `varchar(500)` | 否 | — | 相对 `app.learn.upload-dir` 的裁剪图片路径，不对外 |
| `x` / `y` / `w` / `h` | `double precision` | 否 | — | 原图归一化坐标 |
| `caption` | `varchar(500)` | 否 | `''` | 相邻 `image_caption` 文本 |
| `created_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_exam_asset_task_image (task_id, image_id)`。

### 2.21c `learn_setting`（学习中心全局设置，V20 / ADR-0086）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `key` | `text` | 否 | — | PK，设置键（当前 `ocr_retries`） |
| `value` | `text` | 否 | — | 设置值（`ocr_retries` 取 `0`/`1`/`2`） |
| `updated_at` | `timestamptz` | 否 | `now()` | 最近修改时间 |

V20 初始化 `('ocr_retries','1')`；缺失/非法值读取时回退默认 1。

### 2.22 `learn_summary`（单任务总结）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `task_id` | `uuid` | 否 | — | PK，级联删除 |
| `content` | `text` | 否 | — | Markdown |
| `degraded` | `boolean` | 否 | `false` | true = 模板降级，非模型生成 |
| `model` | `varchar(64)` | 否 | `''` | 生成用模型名；降级为空 |
| `created_at` / `updated_at` | `timestamptz` | 否 | `now()` | 重新总结覆盖同一行 |

### 2.23 `learn_stage_report` / `learn_stage_report_task`（阶段汇总）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `owner_subject` | `varchar(128)` | 否 | — | 归属用户 |
| `child_id` | `uuid` | 否 | — | 级联删除 |
| `from_date` / `to_date` | `date` | 否 | — | `ck_learn_stage_report_range`：`from ≤ to` |
| `task_count` | `int` | 否 | `0` | 参与汇总的任务数 |
| `content` | `text` | 否 | — | Markdown |
| `degraded` | `boolean` | 否 | `false` | 同上 |
| `created_at` | `timestamptz` | 否 | `now()` | — |

`learn_stage_report_task (report_id, task_id)` 复合主键，记录被选中的任务。索引 `idx_learn_stage_report_owner (owner_subject, child_id, created_at DESC)`。

### 2.24 `learn_textbook_job`（教材文档解析任务，ADR-0041）

| 列 | 类型 | 可空 | 默认 | 说明 |
|---|---|---|---|---|
| `id` | `uuid` | 否 | — | PK |
| `owner_subject` | `varchar(128)` | 否 | — | 归属用户（管理员自己的任务） |
| `file_name` | `varchar(200)` | 否 | — | 原始文件名（已去路径/控制字符） |
| `content_type` | `varchar(128)` | 否 | `''` | multipart 声明的类型，仅展示 |
| `byte_size` | `bigint` | 否 | — | `ck_learn_textbook_job_size` >0，实际落盘字节数 |
| `storage_path` | `varchar(500)` | 否 | `''` | 相对路径；解析结束即删文件，仅留作崩溃清理 |
| `status` | `varchar(16)` | 否 | — | `ck_learn_textbook_job_status`：PENDING/PARSING/READY/FAILED |
| `progress` | `int` | 否 | `0` | `ck_learn_textbook_job_progress` 0..100 |
| `message` | `varchar(500)` | 否 | `''` | 失败原因（可直接展示） |
| `draft_json` | `text` | 是 | — | 草稿（与 #34 请求体同构），READY 后写入 |
| `warnings_json` | `text` | 否 | `'[]'` | 解析提示数组，便于排查 |
| `created_at` / `updated_at` | `timestamptz` | 否 | `now()` | — |

索引 `idx_learn_textbook_job_owner (owner_subject, created_at DESC)`。

## 3. 路径契约

> 编号与 `02-design.md §3` 一致。每条给出：权限、入参、返回、错误。
> 公共规则：见 §0.2（分页）、§0.3（错误）、§0.4（空值）；公共错误码见 §4。

### 3.0 视图对象（共用返回结构）

**`AlertView`**（#1）
`id, severity, source, type, resourceId, eventCode, message, firstSeenAt, lastSeenAt, occurrenceCount, fingerprint`

**`AlertHistoryView`**（#2）= `AlertView` + `clearedAt, clearedBy, clearedReason, clearMode`

**`AlertDetailView`**（#3）
`id, status(ACTIVE|CLEARED), severity, source, type, resourceId, eventCode, message, firstSeenAt, lastSeenAt, occurrenceCount, fingerprint, mergeFields{source,type,resourceId,eventCode}, mergeRule, latestPayload, events[AlertEventView], cleared(nullable)`

**`AlertEventView`**（#3 `events[]`）
`id, occurredAt, severity, message, ingress`（`payload` 不进列表，避免响应膨胀；点开单条事件的全文在二期）

**`AuditEventView`**（#6）
`id, occurredAt, actor, actorType, action, targetType, targetId, outcome, source, clientNet, traceId, detail`

**`PageView<T>`**
`items[], total, page, size`

**`AlertSeveritySummaryView`**（#13 返回）
`counts{ CRITICAL, HIGH, MEDIUM, LOW, INFO → long }`，`total: long`（各等级之和）。五个等级恒全部返回，缺省等级补 `0`。

### #1 `GET /api/alerts/active`

权限 `alert:read`。查询参数：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `severity` | string，可重复 | 否 | 多值取并集 |
| `source` | string，可重复 | 否 | 多值取并集 |
| `from` / `to` | ISO-8601 | 否 | 作用于 `lastSeenAt` |
| `page` / `size` | int | 否 | §0.2 |

返回 `200`：

```json
{ "items": [ {
    "id": "…uuid…", "severity": "CRITICAL", "source": "payment-api", "type": "5xx",
    "resourceId": "pay-01", "eventCode": "RULE_503", "message": "…",
    "firstSeenAt": "2026-11-23T02:00:00Z", "lastSeenAt": "2026-11-23T02:05:00Z",
    "occurrenceCount": 12, "fingerprint": "…64 hex…"
  } ], "total": 1, "page": 0, "size": 20 }
```

错误：400（参数非法）。

### #2 `GET /api/alerts/history`

权限 `alert:read`。查询参数：`severity[]`、`source[]`、`clearedBy`、`keyword`、`from`/`to`（作用于 `clearedAt`）、`page`/`size`。

返回 `200`：`items[]` 为 `AlertHistoryView`（§3.0 字段 + `clearedAt` / `clearedBy` / `clearedReason` / `clearMode`）。
错误：400。**不提供导出**（导出只在审计 `#7`）。

### #3 `GET /api/alerts/{id}`

权限 `alert:read`。路径参数 `id`（UUID，非法 UUID → 404）。

返回 `200`（活动或历史都能查，`status` 区分）：

```json
{
  "id": "…", "status": "ACTIVE",
  "severity": "CRITICAL", "source": "payment-api", "type": "5xx",
  "resourceId": "pay-01", "eventCode": "RULE_503",
  "message": "…", "firstSeenAt": "…", "lastSeenAt": "…", "occurrenceCount": 12,
  "fingerprint": "…",
  "mergeFields": { "source": "payment-api", "type": "5xx", "resourceId": "pay-01", "eventCode": "RULE_503" },
  "mergeRule": "source+type+resourceId+eventCode（忽略大小写与首尾空格）",
  "latestPayload": { },
  "events": [ { "id": "…", "occurredAt": "…", "severity": "HIGH", "message": "…", "ingress": "HTTP" } ],
  "cleared": null
}
```

- `events`：最近 20 条（倒序），供 US-B4「原始信息」与 US-D1 证据点开。
- `status='CLEARED'` 时 `cleared = {clearedAt, clearedBy, clearedReason, clearMode}`，且不再有 `latestPayload` 之外的活动语义。
- 错误：404 `ALERT_NOT_FOUND`。

### #4 `POST /api/alerts/{id}/clear`

权限 `alert:clear`。请求体：

```json
{ "reason": "已重启支付网关，观察 5 分钟无复发" }
```

`reason` 可选（0..500）；请求体可为空对象或省略。

返回 `200`：`{ "id": "…", "clearedAt": "…", "clearedBy": "zhangwei" }`。
错误：`404 ALERT_NOT_FOUND`、`409 ALREADY_CLEARED`、`400 VALIDATION_FAILED`、`403 ACCESS_DENIED`（并写审计 `DENIED`）。

### #5 `POST /api/alerts/ingest`

权限 `alert:ingest`。请求体：

```json
{
  "source": "payment-api", "type": "5xx", "resourceId": "pay-01", "eventCode": "RULE_503",
  "severity": "CRITICAL", "message": "HTTP 503 连续 12 次",
  "occurredAt": "2026-11-23T02:00:00Z",
  "payload": { "rule": "RULE_503", "count": 12 }
}
```

- `eventCode`、`payload` 可选；`fingerprint` 字段**不接受**（§1.5）。
- 返回 `202 Accepted`：`{ "id": "…", "created": true, "occurrenceCount": 1, "severity": "CRITICAL", "lastSeenAt": "…" }`
  - `created=false` 表示命中去重、并入已有行。
- 错误：`400 VALIDATION_FAILED`（缺 `source`/`type` 等）、`401`、`403`。

### #6 `GET /api/audit/events`

权限 `audit:read`。查询参数：

| 参数 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `from` / `to` | ISO-8601 | `from` 必填 | 作用于 `occurredAt`；跨度 ≤90 天（NFR-04 前提） |
| `actor` | string | 否 | 精确匹配 |
| `action` | string，可重复 | 否 | 多值并集 |
| `outcome` | string，可重复 | 否 | 多值并集 |
| `page` / `size` | int | 否 | §0.2 |

返回 `200`：

```json
{
  "items": [ {
    "id": "…", "occurredAt": "2026-11-23T02:10:00Z", "actor": "zhangwei", "actorType": "USER",
    "action": "ALERT_CLEARED", "targetType": "ALERT", "targetId": "…uuid…",
    "outcome": "SUCCESS", "source": "APP", "clientNet": "10.20.3.0/24", "traceId": "…",
    "detail": { "path": "/api/alerts/{id}/clear", "method": "POST",
                "alert": { "severity": "CRITICAL", "source": "payment-api", "type": "5xx",
                           "resourceId": "pay-01", "eventCode": "RULE_503",
                           "occurrenceCount": 12, "messageExcerpt": "HTTP 503 连续 12 次" } }
  } ],
  "total": 1, "page": 0, "size": 20,
  "eventsCollected": true, "eventsDisabled": false, "collectorLastRunAt": "2026-11-23T02:10:05Z"
}
```

- `eventsCollected` / `eventsDisabled` / `collectorLastRunAt`：供 US-C1 的「未采集到数据」提示；三个字段**恒存在**。
- 401 不写审计；403 的 `ACCESS_DENIED` 行由 `JsonAccessDeniedHandler` 写入。
- 脱敏视图：若调用方仅拥有 `read_masked`（而非 `read_raw`），返回的 `clientNet`、`traceId` 置 `null`；`targetId` 截断保留前缀段；`detail` 仅保留 §6.1 白名单键，其中敏感值被截断或置 `null`。响应体字段名与结构不变，前端类型无需重新生成。

### #7 `GET /api/audit/events/export`

权限 `audit:export`。查询参数同 `#6`（`from` 必填、跨度 ≤90 天），另加 `format=csv`（唯一支持值，缺省即 csv）。

返回 `200`：`Content-Type: text/csv; charset=utf-8`，带 UTF-8 BOM；`Content-Disposition: attachment; filename="audit-{from}-{to}.csv"`。

列顺序（固定，表头中文）：

```
发生时间,操作人,操作人类型,动作,对象类型,对象,结果,来源,客户端网段,详情摘要
```

- `详情摘要` 为 `detail` 的**单行压缩文本**（`key=value` 用 `; ` 连接），不含换行、不含敏感字段。
- `occurredAt` 用 ISO-8601 UTC。
- 行数上限 50000 → 超限 422 `EXPORT_TOO_LARGE`（提示缩小时间范围）；不允许静默截断。

### #8 `POST /api/ai/briefing/{id}`

权限 `ai:briefing`。路径 `id` 为告警 UUID（活动或历史均可）；请求体可为空。

响应 `200`：`Content-Type: text/event-stream; charset=utf-8`，`Cache-Control: no-cache`，`X-Accel-Buffering: no`。

事件序列：

| event | data | 说明 |
|---|---|---|
| `delta` | `{"text":"…"}` | 逐字/逐段，顺序拼接即全文 |
| `done` | `{"briefing":{…},"degraded":false,"model":"…","promptVersion":"briefing-v1"}` | 完整结构化结果（`degraded=true` 时 `briefing` 退化为 `{"summary":"纯文本"}`） |
| `error` | `{"code":"AI_UNAVAILABLE","message":"…","traceId":"…"}` | 终止事件；之后连接关闭 |

`briefing` 结构（非降级时）：

```json
{
  "impact":    [ { "text": "…", "confidence": 0.8, "evidenceEventIds": ["…uuid…"] } ],
  "hypotheses":[ { "text": "…", "confidence": 0.6, "evidenceEventIds": ["…"] } ],
  "actions":   [ { "text": "…", "priority": "HIGH", "evidenceEventIds": ["…"] } ]
}
```

- `confidence` ∈ [0,1]；`evidenceEventIds` 必须是本次输入事件集合的子集（否则后端丢弃该条并记录 `guardrail=evidence_dropped`）。
- 首字节 < 2s（US-D1）；模型不可达 → 在 SSE 内发 `error` 事件，且 HTTP 状态已是 200（流已开始；若在首字节前失败则返回 `503` + 普通 JSON envelope）。
- 404 `ALERT_NOT_FOUND`；403。

### #9 `POST /api/ai/query`

权限 `ai:query`。请求体：

```json
{ "question": "昨天下午有没有支付相关的严重告警", "limit": 20 }
```

返回 `200`：

```json
{
  "filter": { "scope": "active", "from": "2026-11-22T04:00:00Z", "to": "2026-11-22T10:00:00Z",
              "severities": ["CRITICAL"], "sources": [], "keyword": "支付", "clearedBy": null },
  "items": [ /* AlertView 或 AlertHistoryView，取决于 scope */ ],
  "total": 3, "page": 0, "size": 20,
  "explanation": "按 2026-11-22 12:00–18:00（Asia/Shanghai）查询 CRITICAL 且描述含「支付」的活动告警",
  "droppedFields": []
}
```

- `filter` 只允许这些键：`scope(active|history)`、`from`、`to`、`severities`、`sources`、`keyword`、`clearedBy`。**其他键一律拒绝**，写进 `droppedFields` 并在 422 时说明。
- `filter` 必须原样展示给用户（US-D2）；`explanation` 用业务时区描述范围。
- 错误：`422 AI_UNPARSEABLE`（超出能力，`message` 要列出可查字段）、`503 AI_UNAVAILABLE`、`400 VALIDATION_FAILED`（`question` 长度）、403。
- **绝不生成 SQL**：模型只输出上述 JSON，由后端映射到既有的 `AlertReadPort.query(...)`。

### #10 `GET /api/ai/digest`（二期，契约位保留）

本期**不实现**：请求返回 `404 NOT_FOUND`。二期返回 `{ "summaryMarkdown": "…", "citations": ["<auditEventId>"], "generatedAt": "…", "degraded": false }`，每条摘要都必须能指到真实审计 id。

### #11 `GET /api/whoami`

权限 `whoami:read`（只要认证通过即满足，用于前端渲染与 T02 验收）。

返回 `200`：

```json
{
  "username": "zhangwei",
  "subject": "b1f2…",
  "roles": ["operator"],
  "permissions": [ { "obj": "alert", "act": "read" }, { "obj": "alert", "act": "clear" } ]
}
```

- `roles`：只含 `02-design.md §4.3` 定义的受管角色；空数组表示无权限。
- `permissions`：按当前角色对 `§5.1` 全量 `obj×act` 求值后的允许集合，前端据此禁用按钮（US-A3），**不在前端判断角色名**。
- 无 token → `401 UNAUTHORIZED`（由 entry point 输出）。

### #12 `GET /api/_perm/check`（调试端点，仅非 prod）

开关 `app.security.test-endpoints=true` 且 profile ≠ prod；prod 下该路径不存在（404）。

参数：`obj`（必填，§5.1 五值之一）、`act`（必填，八值之一）。

返回 `200`：`{ "allowed": true, "roles": ["operator"], "obj": "alert", "act": "clear" }`
错误：400（未知 obj/act）、401。

### #13 `GET /api/alerts/severity-summary`（dashboard 汇总）

权限 `alert:read`。无查询参数。

返回 `200`：

```json
{
  "counts": { "CRITICAL": 2, "HIGH": 5, "MEDIUM": 3, "LOW": 1, "INFO": 0 },
  "total": 11
}
```

字段：`counts` 五个等级恒全部返回，缺省等级补 `0`；`total` 为各等级之和。错误：400、401、403、500（公共错误码 §4）。

### #14 `POST /api/weather/locations`

权限 `weather:configure`。请求体：

```json
{ "location": "shanghai", "latitude": 31.2304, "longitude": 121.4737 }
```

- `location` 必填，城市 key，例如 `shanghai`（大小写不敏感，入库统一小写）；
- `latitude` / `longitude` 可选，必须同时提供；缺省时使用 `app.weather.coordinates` 中该城市的坐标；
- 城市既无显式坐标、也不在 `app.weather.coordinates` 中时仍可注册，但采集会失败并在 `POST /api/weather/collect` 的 `failures` 中报告；
- 城市可按方向覆盖门限（`app.weather.rules-file` 的 `cities`），未覆盖时使用 `defaults`；
- 添加后立即生效并写入 `app.weather.registry-file`，定时任务下一轮即采用新城市。

返回 `200`：`{ "location": "shanghai", "status": "registered" }`。
错误：`400 VALIDATION_FAILED`（location 为空、只给一个坐标、坐标超出范围）、`403 ACCESS_DENIED`（无 `weather:configure` 权限）。

### #15 `POST /api/weather/collect`

权限 `weather:configure`。无请求体。

立即对**所有已注册城市**各执行一次 Open-Meteo 采集并发布到 `weather.observation`；注册城市为空时回退 `app.weather.locations`；单个城市失败不阻断其他城市。

返回 `200`：`{ "count": 2, "succeeded": 1, "failed": 1, "failures": [{ "location": "beijing", "reason": "..." }] }`；无城市可采集时返回 `{ "message": "no locations registered", "count": 0, "succeeded": 0, "failed": 0, "failures": [] }`。
错误：`403 ACCESS_DENIED`（无 `weather:configure` 权限）。

### #17 `GET /api/weather/locations`

权限 `weather:configure`。返回已注册城市：

```json
{
  "locations": [ { "location": "chengdu", "latitude": 30.5728, "longitude": 104.0668 } ],
  "persisted": true
}
```

注册表为空时回退 `app.weather.locations` 并返回 `persisted: false`（坐标为配置值或 `null`）。错误：401、403。

### #18 `DELETE /api/weather/locations/{location}`

权限 `weather:configure`。删除注册城市并持久化。

- 后续采集不再包含该城市；
- **不删除**已有活动告警；当日 `WEATHER_DAILY_*` 仍由零点任务 SYSTEM 清除；
- 重新添加后，同一天的告警沿用同一指纹（`eventCode`）继续更新级别与 `occurrenceCount`；
- 注册表非空且不含该城市时，消费者跳过其迟到观测，不再生成新告警。

返回 `200`：`{ "location": "chengdu", "status": "removed" }`；未注册返回 `404 NOT_FOUND`。错误：401、403、404。

### #19 `GET /api/weather/observations`

权限 `alert:read`（告警详情页展示曲线）。参数：`locationKey` 必填；`date` 可选（`YYYY-MM-DD`，按 `app.business-zone` 解释，缺省今天）。

返回 `200`：

```json
{
  "locationKey": "chengdu",
  "date": "2026-12-08",
  "points": [ { "observedAt": "2026-12-08T02:00:00Z", "temperatureC": 9.0, "precipitationMm": 0.0, "severity": "MEDIUM" } ]
}
```

按 `observed_at` 升序，最多 500 点；`severity` 按该城市生效门限实时计算，不返回原始供应商 payload。错误：400（缺 locationKey/日期非法）、401、403。

### #20 `POST /api/site/visits`

**匿名**，无 Casbin 权限。每次调用把 `app.business-zone` 当天计数 +1，返回：

```json
{ "today": 3, "total": 10 }
```

首页每次页面加载（浏览器刷新）调用一次；语言切换/内部重渲染不重复计数。数据库不可用返回 `500 INTERNAL_ERROR`，首页静默隐藏计数（ADR-0034）。

### #21 `GET /api/site/visits`

**匿名**只读，返回 `{ "today": 3, "total": 10 }`，不增加计数。错误：500。

### #22 `POST /api/guestbook/messages`

权限 `guestbook:write`（admin / operator / viewer，含 guest）。请求体：

```json
{ "content": "第一条留言" }
```

作者从 JWT 取（`preferred_username` + `sub`），请求体不接受作者字段。返回 `200`：

```json
{ "id": "uuid", "author": "guest", "content": "第一条留言", "createdAt": "2026-12-10T04:00:00Z" }
```

限流：同一 `sub` 10 秒内最多 1 条、滚动 1 小时最多 30 条，超限 `429 RATE_LIMITED`。错误：400（空/超长）、401、403、429。

### #23 `GET /api/guestbook/messages`

权限 `guestbook:read`（**由 Casbin 决定**；本期仅 admin 拥有）。参数 `page`（0 基）、`size`（默认 20，>100 按 100）。返回：

```json
{ "items": [ { "id": "uuid", "author": "guest", "content": "…", "createdAt": "…" } ], "total": 1, "page": 0, "size": 20 }
```

按 `created_at DESC, id DESC` 排序；集合为空返回 `items: []`。错误：400、401、403。

### #24 `GET /api/learn/profile`

权限 `learn:read`。返回当前用户档案；未设置时 `configured=false`：

```json
{ "userId": "uuid", "displayName": "小明妈妈", "role": "PARENT", "configured": true }
```

错误：401、403。

### #25 `PUT /api/learn/profile`

权限 `learn:write`。请求体 `{"displayName":"小明妈妈","role":"PARENT"}`，`role` ∈ `PARENT/TEACHER/STUDENT`。
返回同 `#24`（`configured=true`）。错误：400、401、403。

### #26 `GET /api/learn/children`

权限 `learn:read`。返回当前用户的孩子及其年级列表（空集合返回 `[]`）：

```json
[{ "id": "uuid", "name": "小明", "createdAt": "…",
   "grades": [{ "id": "uuid", "grade": "三年级上", "subject": "数学",
                "publisher": "示例出版社", "edition": "示例版", "effective": true, "textbookMissing": false }] }]
```

### #27 `POST /api/learn/children`

权限 `learn:write`。请求体 `{"name":"小明"}`，返回 `201`-语义的 `LearnChildView`（HTTP 200）。
错误：400（空名/超长）、401、403。

### #28 `DELETE /api/learn/children/{childId}`

权限 `learn:write`。只能删自己的孩子。级联删除该孩子的年级、任务、标注与总结，并清理任务落盘图片目录（ADR-0069 #114）；前端删除前二次确认提示不可恢复。错误：401、403、404。

### #29 `POST /api/learn/children/{childId}/grades`

权限 `learn:write`。请求体：

```json
{ "grade": "三年级上", "subject": "数学", "publisher": "示例出版社", "edition": "示例版", "effective": true }
```

- 该孩子该学科还没有生效年级时，本次自动生效（ADR-0067 按学科唯一）。
- 新增或修改的档案（年级/教材）始终有效（同学科旧档案自动取消生效；不同学科可同时各有一个生效年级）；前端不再提供「设为失效」操作。
- 年级可带学期（`七年级上`/`七年级下`），后端教材查找未命中时会回退基础年级（`七年级`）兼容旧教材。
错误：400、401、403、404。

### #30 `POST /api/learn/children/{childId}/grades/{gradeId}/effective`

权限 `learn:write`。把指定年级设为其学科的唯一生效年级（不影响其它学科），返回更新后的 `LearnGradeView`。错误：401、403、404。

### #30b `DELETE /api/learn/children/{childId}/grades/{gradeId}/effective`

权限 `learn:write`。取消该年级的生效状态（该学科不再有生效年级），返回更新后的 `LearnGradeView`。错误：401、403、404。

### #30c `GET /api/learn/children/{childId}/grades/{gradeId}/impact`

权限 `learn:read`。返回删除该年级/教材前的影响统计 `{taskCount, reportCount}`（关联作业数与阶段汇总数）。错误：401、403、404。

### #31 `DELETE /api/learn/children/{childId}/grades/{gradeId}`

权限 `learn:write`。删除该年级/教材档案，并同时删除其关联的作业（图片/标注/总结文件）及关联阶段汇总；错误：401、403、404。

### #31b `PUT /api/learn/children/{childId}/grades/{gradeId}`

权限 `learn:write`。请求体同 `#29`，修改年级/教材绑定（教材失效后重新选择，ADR-0069 #48）。返回更新后的 `LearnGradeView`。错误：400、401、403、404。

### #32 `GET /api/learn/textbooks?subject&grade`

权限 `learn:curate`（仅 admin，ADR-0069 #118；非管理员隐藏知识库）。教材目录（全局共享，不属于某个用户）；`subject`/`grade` 为空表示不过滤：

```json
[{ "id": "uuid", "subject": "数学", "grade": "三年级", "publisher": "示例出版社",
   "edition": "示例版", "title": "三年级数学（自编示例教材）", "source": "BUILTIN",
   "chapterCount": 3, "knowledgePointCount": 8, "chunkCount": 9 }]
```

### #33 `GET /api/learn/textbooks/{id}`

权限 `learn:curate`（仅 admin，ADR-0069 #118）。返回教材元数据 + 章节树（`chapters` 含 `parentId`、`path`、`pageFrom/pageTo`、`charCount`、`preview`、`content` 与 `knowledgePoints`）。错误：404（ADR-0076 增加 `content`）。

### #34 `POST /api/learn/textbooks/import`

权限 `learn:curate`（仅 admin）。请求体：

```json
{ "textbook": { "subject": "数学", "grade": "三年级", "publisher": "…", "edition": "…", "title": "…" },
  "chapters": [ { "title": "第一单元 小数乘法", "knowledgePoints": [ { "code": "M3-1-0", "name": "小数乘法的意义", "description": "…" } ],
                  "children": [ { "title": "1.1 小数乘整数", "content": "…",
                                  "knowledgePoints": [ { "code": "M3-1-1-1", "name": "…" } ] } ] } ] }
```

- 按 `(subject, grade, publisher, edition)` 幂等：已存在的 UPLOADED 教材整体替换章节。
- 内置示例教材（`source=BUILTIN`）不可被导入覆盖。
- `content` 为空时用「章节路径 + 知识点」合成切片；超过 2000 字自动切分。
- 请求体上限 `app.learn.max-textbook-bytes`（默认 8MB，按实际读取字节数计，chunked 也生效）。
错误：400、401、403。

### #35 `DELETE /api/learn/textbooks/{id}`

权限 `learn:curate`。内置示例教材与导入教材均可删除（ADR-0076）；有孩子档案引用该教材时需 `?force=true` 确认（ADR-0069 #48），否则 409。删除后这些档案年级的 `textbookMissing=true`。
错误：401、403、404、409。

### #35b `GET /api/learn/textbooks/{id}/linked-children`

权限 `learn:curate`。返回正在使用该教材的孩子档案（`childId/childName/gradeId/grade/subject/publisher/edition`），删除前提示确认。错误：401、403、404。

### #35c `GET /api/learn/textbook-options`

权限 `learn:read`。孩子档案选择年级/教材用的教材基础选项（不含章节与正文，`LearnTextbookOptionView`）；普通用户可用，但看不到完整知识库。错误：401、403。

### #55 `POST /api/learn/textbook-jobs`

权限 `learn:curate`（仅 admin）。`multipart/form-data`：

| part | 必填 | 内容 |
|---|---|---|
| `file` | 是 | 主文件：MinerU JSON（`pdf_info` / `pages` / `content_list` 三种形状）、`.docx` 或 `.pdf`，≤100MB |
| `reference` | 否 | MinerU 导出的 `.md`，≤8MB；**只用于校对预览与标题序列比对，不参与建库**（ADR-0045） |

**202 Accepted**，返回任务：

```json
{ "id": "uuid", "fileName": "book.json", "byteSize": 1048576,
  "status": "PENDING", "progress": 0, "message": "", "referenceName": "book.md",
  "createdAt": "2026-12-11T02:00:00Z", "updatedAt": "2026-12-11T02:00:00Z" }
```

- **同步只做落盘**：文件按 64KB 流式写入 `learn-data/textbook-jobs/<jobId>/`，解析在后台虚拟线程执行；
  大文件不再占用 HTTP 线程（ADR-0041）。
- 解析结束（成功或失败）立即删除主文件；草稿存 `draft_json`；参考 Markdown 保留到任务删除。
- 扫描页（没有文字层且含位图）在后台逐页调用视觉模型 OCR（ADR-0042），进度照常推进到 100；
  OCR 结果并入 `draft`，并在 `warnings` 里列出被识别的页码。
- 服务重启把停滞超过 30 分钟的 `PENDING`/`PARSING` 置 `FAILED`。
- 错误：400（格式/大小/空文件）、401、403。

### #56 `GET /api/learn/textbook-jobs?limit=20`

权限 `learn:curate`。返回当前用户最近的任务数组（`limit` 1..50，缺省 20），元素同 #55 的返回。

### #57 `GET /api/learn/textbook-jobs/{id}`

权限 `learn:curate`。返回任务详情；`status=READY` 时附草稿（结构与 #34 请求体一致）：

```json
{ "id": "uuid", "fileName": "三年级数学.docx", "byteSize": 1048576,
  "status": "READY", "progress": 100, "message": "",
  "createdAt": "…", "updatedAt": "…",
  "draft": { "textbook": { "subject": "", "grade": "", "publisher": "", "edition": "", "title": "三年级数学" },
             "chapters": [ { "title": "第一单元", "content": "…", "children": [], "knowledgePoints": [], "pageFrom": 7, "pageTo": 29 } ],
             "warnings": ["请补全学科与年级：错题定位按「学科 + 年级」精确匹配孩子的生效年级"],
             "stats": { "chapters": 144, "knowledgePoints": 138, "charCount": 77891, "sourceChars": 86252,
                        "droppedToc": 9, "droppedFront": 8, "droppedAuthors": 31, "demoted": 56, "demotedToBody": 10 } } }
```

- 其它状态 `draft` 为 `null`；`FAILED` 时 `message` 是可直接展示的原因
  （页数超限 / OCR 未配置 / OCR 页数超限 / 正文过长 / 文件损坏或加密）。
- `textbook.subject`/`grade` 留空是预期行为：解析无法可靠得知，需管理员填写。
- 老式 `.doc` 不支持（提示另存为 .docx）；`.md` 不能作主文件（提示放到 `reference`）。
- `stats` 用于校对：正文覆盖率 = `charCount / sourceChars`，低于 90% 会追加 warning（ADR-0045 §4）。
- 错误：401、403、404。

### #57b `GET /api/learn/textbook-jobs/{id}/reference`

权限 `learn:curate`。返回校对参考 Markdown 原文（`text/markdown;charset=UTF-8`）；
未上传参考文件时 404。错误：401、403、404。

### #58 `DELETE /api/learn/textbook-jobs/{id}`

权限 `learn:curate`。删除任务、草稿与参考 Markdown（主文件解析结束时已删）。错误：401、403、404。

### #53 `GET /api/learn/textbooks/{id}/export`

权限 `learn:read`。返回与 #34 请求体**完全同构**的草稿（`textbook` + `chapters` + 空 `warnings`），
行文由该教材的切片按 `ordinal` 拼回；超过 20000 字的章节会拆成「（续 N）」子章。
可用于「导出 → 修改 → 回传」维护教材。错误：401、403、404。

### #54 `GET /api/learn/capabilities`

权限 `learn:read`。返回 `{"canCurate": true|false, "canConfigure": true|false}`，供学习中心前端显隐教材管理区与设置区。
这只是体验层开关，导入/删除/设置修改仍由 Casbin 的 `learn:curate` / `learn:configure` 把关。

### #36 `POST /api/learn/tasks`

权限 `learn:write`。请求体 `{"childId":"uuid","gradeId":"uuid（可选）","title":"单元测验","unitNo":3,"examDate":"2026-12-14"}`。
`gradeId` 缺省取该孩子当前生效年级；没有生效年级则 400；`unitNo` 可为 null（未知），非空须在 1..99；
`unitLabel` 可选（期中/期末/自定义文本，≤32 字），`unitNo` 非空时忽略 `unitLabel`；
`examDate` 可选，缺省当天。
返回 `LearnTaskView`（`status=PENDING`，带 `unitNo`、`unitLabel`、`examDate`）。错误：400、401、403、404。

### #37 `GET /api/learn/tasks?childId&page&size`

权限 `learn:read`。只返回当前用户的任务，按 `deprecated ASC, created_at DESC, id DESC`（废弃任务置底，ADR-0061 #104）。
`items` 为 `LearnTaskSummaryView`（含 `gradeId/grade/subject/wrongCount/examDate/deprecated` 摘要；不含图片、标注明细与正文），分页规则见 §0.2。错误：400、401、403。

### #38 `GET /api/learn/tasks/{taskId}`

权限 `learn:read`。返回：

```json
{ "id": "uuid", "childId": "uuid", "gradeId": "uuid", "title": "单元测验", "unitNo": 3, "unitLabel": "", "examDate": "2026-12-14",
  "status": "ANALYZED", "progress": 100, "imageCount": 2, "errorMessage": "", "note": "第五大题审题不清",
  "recognizePromptExtra": "", "recognizePromptUsed": "",
  "createdAt": "…", "updatedAt": "…",
  "images": [{ "id": "uuid", "ordinal": 1, "fileName": "p1.jpg", "contentType": "image/jpeg", "byteSize": 12345 }],
  "annotations": [ { "id": "uuid", "imageId": "uuid", "x": 0.1, "y": 0.2, "w": 0.3, "h": 0.1,
                     "label": "积的小数点位置错误", "errorType": "计算错误", "questionType": "计算", "status": "WRONG",
                     "chapterId": "uuid", "chapterPath": "第一单元 小数乘法 / 1.1 小数乘整数",
                     "knowledgePointId": "uuid", "knowledgePointName": "积中小数点定位",
                     "confidence": 0.8, "source": "MODEL", "questionText": "1. 3.5×4=?\nA. 10 B. 14",
                     "editedQuestionText": "", "activeVersion": "ORIGINAL", "mergedInto": null, "sortOrder": null } ],
  "hasSummary": false,
  "analysisCount": 1, "canReanalyze": true, "deprecated": false,
  "stats": { "tp": 1, "fn": 0, "fp": 0, "total": 1,
             "recall": 1.0, "precision": 1.0, "accuracy": 1.0 } }
```

错误：401、403、404（含「不是你的任务」）。
返回包含任务年级元信息 `grade/subject/publisher/edition`（ADR-0057 #93）。
`images[].analyzed` 表示该页是否已识别；`annotations[].autoStatus` 为模型原始判定（手工新增为 null，ADR-0056）。
`annotations[].questionText` 为完整题目原文（含选项；ADR-0062），旧数据为空时服务端按该图 OCR 诊断块回推，失败回退 `stem/label`。
`annotations[].editedQuestionText/activeVersion` 为题目修改版本与当前版本；`mergedInto` 非空表示已合并到其他题；`sortOrder` 为自定义排序（ADR-0074 #142）；`boxEdited` 表示标记框被手动调整过（ADR-0078 #149）。
删除标注不再物理删除或置 `DELETED`，改为 `status=CORRECT` 保留在数据库中（保留 `autoStatus` 计入 FP；ADR-0073 #128）。
`stats` 只返回 `tp/fn/fp/total/recall/precision/accuracy`（ADR-0056 #90），已合并的源题目不计入统计。

### #80 `GET /api/learn/tasks/{taskId}/status`

权限 `learn:read`。识别进度轮询用轻量状态（ADR-0107），只返回任务头字段，不含图片、标注与统计：

```json
{ "id": "uuid", "status": "ANALYZING", "progress": 42, "errorMessage": "", "updatedAt": "…" }
```

任务不存在或不属于当前用户返回 404。前端在任务 `ANALYZING` 时每 2 秒轮询本接口（页面隐藏时暂停，回到前台立即查一次，连续失败退避），
状态进入终态后再拉一次 #38 详情。错误：401、403、404。

`recognizePromptUsed` 为本次识别开始时实际使用的提示词快照（作业专用优先，否则为设置页当前生效预设；ADR-0119），
仅在识别开始后写入；前端详情页仅对 `learn:configure` 用户展示。

### #39 `DELETE /api/learn/tasks/{taskId}`

权限 `learn:write`。**必须先废弃**（#67 `deprecated=true`）才能彻底删除；未废弃返回 `409`。删除任务、图片文件与级联数据。错误：401、403、404、409。

### #64 `PATCH /api/learn/tasks/{taskId}`

权限 `learn:write`。请求可传 `title`（1..200）、`gradeId`、`unitNo`、`unitLabel`、`examDate`；
仅传 `title` 时只改名，其余字段为空保留任务原单元/日期/年级；同时传其他字段时按提交值更新（`unitNo` 为 null 即「未知」）。
若 `gradeId/unitNo/unitLabel` 发生变化，后端自动对未挂章节的标注重新关联教材（ADR-0058 #95、ADR-0116）；
作业关联了编号单元（`unitNo`）时，未精确命中的标注（AI 与手工）默认挂到该单元根章节。
返回 Task 详情（含 `grade/subject/publisher/edition`）。错误：400、401、403、404。

### #81 `PUT /api/learn/tasks/{taskId}/note`

权限 `learn:write`。设置/清空作业备注（ADR-0113）：请求体 `{"note": "本次考试粗心，第五大题需要重做"}`，
`note` 可为空串（清空），最长 2000 字符；不影响任务状态、标注与总结。返回最新 `LearnTaskView`。错误：400（超长）、401、403、404。

### #82 `PUT /api/learn/tasks/{taskId}/recognize-prompt`

权限 `learn:configure`（与设置页相同，仅管理员）。设置/清空该作业专用识别提示词（ADR-0117）：
请求体 `{"recognizePromptExtra": "只标数学错题"}`，≤1000 字，空串表示使用设置里的全局提示词。
仅识别前可修改：已识别（`analysisCount > 0` 或状态 `ANALYZING/ANALYZED/SUMMARIZED`）返回 409。
识别时优先使用专用提示词，未设置时回退 `#74` 的全局提示词；复制作业（#65）时一并复制。返回最新 `LearnTaskView`。
错误：400、401、403、404、409。

### #67 `POST /api/learn/tasks/{taskId}/deprecate?deprecated=true|false`

权限 `learn:write`。废弃/恢复任务（ADR-0061 #104）：只改 `deprecated` 标记，不删除图片/标注/总结；返回最新 Task 详情。
被废弃任务在列表置底灰显，不参与阶段汇总。错误：400、401、403、404。

### #65 `POST /api/learn/tasks/{taskId}/copy`

权限 `learn:write`。复制创建信息（孩子/年级/单元/做题日期）与图片文件，标题追加「（副本）」，不复制标注与总结；
新任务 `status=PENDING`、`analysisCount=0`、各页 `analyzed=false`。返回新任务详情。错误：401、403、404。

### #40 `POST /api/learn/tasks/{taskId}/images`（multipart）

权限 `learn:write`。part 名 `file`；仅 jpeg/png/webp，单张 ≤8MB，每任务 ≤14 张。
返回 `LearnImageView`。上传成功后任务回到 `PENDING`（旧分析结果不再代表新图）。
错误：400（类型/大小/数量/空文件）、401、403、404。

### #41 `GET /api/learn/tasks/{taskId}/images/{imageId}`

权限 `learn:read`。返回图片二进制（`Content-Type` 为原类型，`Cache-Control: no-store`）。
必须带 Bearer，不提供可猜的静态 URL。错误：401、403、404。

### #41 补充（ADR-0056 #88）

`GET /api/learn/tasks/{taskId}/images/{imageId}?variant=original|preview`：
`preview` 返回最大边 1600 的 JPEG 预览（磁盘缓存），响应带 `ETag` 与 `Cache-Control: private, max-age=86400`，
支持 `If-None-Match` 返回 304。仍要求 `learn:read`。错误：401、403、404。

### #42 `DELETE /api/learn/tasks/{taskId}/images/{imageId}`

权限 `learn:write`。未总结前允许删除图片（ADR-0115）：已生成总结 `SUMMARIZED` 或识别中 `ANALYZING` 返回 409。
删除该页图片、该页识别产生的标注（错题/全题）与结构化试卷内容（含配图资产）；剩余图片按顺序重排为 1..n。
若任务此前为 `ANALYZED` 且仍有图片则保持 `ANALYZED`（进度 100），否则回到 `PENDING`。错误：401、403、404、409。

### #43 `POST /api/learn/tasks/{taskId}/analyze?modelId&purpose`

权限 `learn:write`。`modelId` 可选；`purpose` 可选 `rich_layout_recognition`（默认）/ `text_recognition`（用于对比，ADR-0069 #123）。
始终调用已配置视觉模型（未配置时保留纯 OCR 题块，不再有「识别调用大模型」开关；红迹兜底已移除，ADR-0069 #119）。
异步触发识别，立即返回 `status=ANALYZING`；前端轮询 `#80` 的 `progress`（ADR-0107）。
作业关联了编号单元时，AI 识别产生的标记未精确命中章节则默认关联该单元根章节（ADR-0116）。
若作业设置了专用提示词（#82），识别使用该提示词覆盖全局提示词；未设置回退全局（ADR-0117）。
每张图识别后写入 V11 诊断快照并输出 `action=learn_pipeline_counts` 日志；某图无候选时保留旧模型标注，不再整任务清空。
`analysisCount >= 1` 或已有图片置 `analyzed_at` 时返回 409（识别只能一次，ADR-0069 #122）；
识别开始时该任务所有图片置 `analyzed_at`。
流程：OCR 先生成全部题块（默认 CORRECT，保留完整题目含选项）→ 逐题块裁剪小图由模型判定是否错题/题型/错因。
OCR 默认 `app.learn.ocr.purpose=rich_layout_recognition`（ADR-0055）：返回
`<｜ref｜>类型<｜/ref｜><｜box｜>[[x1,y1,x2,y2]]<｜/box｜> 正文`，坐标 0–1000 归一化，
解析时取 `</box>` 后正文、跳过 `image/list/page_number` 空块、过滤零面积与连续重复块；
`text_recognition` 只返回纯文本无坐标，不再作为默认。
已在 `ANALYZING` 时幂等返回当前状态。无图片、状态不允许（`SUMMARIZED`）返回 400。
未配置 `app.ai.vision-model` 时不报错：任务仍进入 `ANALYZED`，但无模型标注，`errorMessage` 提示需人工标注。
错误：400、401、403、404。

### #44 `POST /api/learn/tasks/{taskId}/annotations`

权限 `learn:write`。请求体：

```json
{ "imageId": "uuid", "x": 0.1, "y": 0.2, "w": 0.3, "h": 0.1, "label": "积的小数点位置错误",
  "errorType": "计算错误", "questionType": "计算", "status": "WRONG", "chapterId": "uuid（可选）", "knowledgePointId": "uuid（可选）" }
```

- 坐标必须归一化在 0..1 内且 `w,h > 0`。
- `knowledgePointId` 存在时以其所属章节为准；与显式 `chapterId` 冲突则 400。
- 作业关联了编号单元且未显式传 `chapterId` 时，未精确命中的标注默认关联该单元根章节（ADR-0116）。
返回 `LearnAnnotationView`（`source=MANUAL`、`confidence=1`）。错误：400、401、403、404。

### #45 `PATCH /api/learn/tasks/{taskId}/annotations/{annotationId}`

权限 `learn:write`。字段同 `#44`。不允许把标注改到另一张图片（`imageId` 必须与原标注一致），否则 400。
修改后 `source` 置为 `MANUAL`。错误：400、401、403、404。

### #46 `DELETE /api/learn/tasks/{taskId}/annotations/{annotationId}`

权限 `learn:write`。删除标记框：标注记录不删除，统一标记为 `status=CORRECT`（保留 `auto_status` 以便统计 FP），
题目仍保留在全题集中（ADR-0073 #128）。错误：401、403、404。

### #68 `PATCH /api/learn/tasks/{taskId}/annotations/{annotationId}/question`

权限 `learn:write`。请求体 `{ "questionText": "…（可选，≤20000）", "activeVersion": "ORIGINAL|EDITED（可选）" }`。
`questionText` 写入修改版本并切换为 `EDITED`；重复编辑覆盖同一修改版本，原始 `question_text` 不删除；
仅传 `activeVersion` 可在原始/修改版本间切换（无修改版本时切到 `EDITED` 返回 400）。
返回 `LearnAnnotationView`。错误：400、401、403、404。

### #69 `POST /api/learn/tasks/{taskId}/annotations/merge`

权限 `learn:write`。请求体 `{ "annotationIds": ["uuid", "uuid"] }`（至少 2 个、均属当前任务且未合并）。
按当前展示文本拼接写入首题修改版本，其余源题目保留并写入 `mergedInto=首题`；返回最新 Task 详情。
错误：400、401、403、404。

### #71 `POST /api/learn/tasks/{taskId}/annotations/{annotationId}/recognize-box?purpose`

权限 `learn:write`。可选请求体 `{ "x":0.1,"y":0.2,"w":0.3,"h":0.1 }` 传当前未保存的框；不传则用已保存框。
只调用 OCR（沿用 `purpose`，默认富版面），把裁剪出的框识别文字写入 `editedQuestionText` 并置 `activeVersion=EDITED`、`boxEdited=false`；原始 `questionText` 保留。
OCR 未配置/为空/失败返回 400，消息提示用户手动修改，不覆盖原文本。返回 `LearnAnnotationView`。错误：400、401、403、404。

### #72 `POST /api/learn/tasks/{taskId}/annotations/recognize-boxes?purpose`

权限 `learn:write`。请求体 `{ "annotationIds": ["uuid", "…"], "boxes": [{ "annotationId":"uuid","x":0.1,"y":0.2,"w":0.3,"h":0.1 }] }`（单次 1..8 个，`boxes` 可选）。
多个框裁剪后统一宽度纵向拼接成一张带分隔带的图一次 OCR，再按坐标归属回各框；单框也走同一逻辑。
成功项写入 `editedQuestionText`/`activeVersion=EDITED`/`boxEdited=false`；失败项保持原文本并在 `items[].message` 提示手动修改。
返回 `LearnBoxRecognizeView { items: [{ annotationId, success, questionText, message }] }`。错误：400、401、403、404。

### #70 `PATCH /api/learn/tasks/{taskId}/annotations/order`

权限 `learn:write`。请求体 `{ "annotationIds": ["uuid", "…"] }`，按数组顺序写 `sort_order`（1..n）；
仅允许当前任务下的标注 id。返回最新 Task 详情。错误：400、401、403、404。

### #47 `POST /api/learn/tasks/{taskId}/summary?modelId`

权限 `learn:write`。`modelId` 可选（非法返回 400）。要求状态为 `ANALYZED` 或 `SUMMARIZED`，且所有图片均已识别（`analyzed=true`），否则 400（ADR-0069 #122）。生成后任务置 `SUMMARIZED`。
「知识点定位」每项格式为 `- 错题 1、2：章节路径 / 知识点（N 处） · 第 X–Y 页`（无页码省略），错题编号对应错题列表序号（ADR-0058 #94）。返回：

```json
{ "taskId": "uuid", "content": "## 错题概览\n…", "degraded": false, "model": "gpt-4o-mini", "createdAt": "…" }
```

- 模型只能引用召回候选里的章节/知识点；未配置模型或调用失败时返回模板总结，`degraded=true`、`model=""`。
- 重复调用覆盖同一行（`learn_summary` 以 `task_id` 为主键）。生成后任务置 `SUMMARIZED`，该作业的标注/图片/识别写操作全部锁定，返回 409（ADR-0100）。
错误：400、401、403、404。

`POST` 每任务仅允许一次：已存在总结时返回 409（ADR-0056 #85）。

### #66 `POST /api/learn/tasks/{taskId}/reassociate`

权限 `learn:write`。按当前任务的教材/单元重新检索未挂章节的 WRONG 标注并回写 `chapter_id`/`knowledge_point_id`
（关键词匹配 + 相似度兜底，ADR-0058），返回最新 Task 详情。错误：400（任务缺年级）、401、403、404。

### #48 `GET /api/learn/tasks/{taskId}/summary`

权限 `learn:read`。返回 `#47` 的结构；还没有总结返回 404。错误：401、403、404。

### #48b `DELETE /api/learn/tasks/{taskId}/summary`

权限 `learn:write`。撤销任务总结（ADR-0100）：删除 `learn_summary` 并把任务状态回退为 `ANALYZED`，标注与图片恢复可编辑。
任务当前不是 `SUMMARIZED` 返回 409。错误：401、403、404、409。

### #49 `POST /api/learn/stage-reports?modelId`

权限 `learn:write`。`modelId` 可选（非法返回 400）。请求体：

```json
{ "childId": "uuid", "from": "2026-12-01", "to": "2026-12-10", "taskIds": ["uuid"] }
```

- `taskIds` 为空时取该孩子在该窗口内创建、状态为 `ANALYZED/SUMMARIZED` 且未废弃的任务；显式传入时只接受属于该孩子、状态合法且未废弃的任务。
- `from/to` 可空：仅显式传 `taskIds` 时，缺失端按所选任务做题日期（`examDate`，缺失回退创建日期）推导（ADR-0061 #99）；`taskIds` 为空时两端必填。
- 窗口 `from ≤ to` 且跨度 ≤366 天；没有可用任务返回 400。
- 阶段汇总依赖单份作业总结（ADR-0100）：所选任务中缺少总结的会先生成单份总结（任务置 `SUMMARIZED` 并锁定标注），再汇总。
返回 `LearnStageReportView`（`content` 为 Markdown，`tasks` 为关联作业 `id/title/examDate`，`degraded` 语义同 `#47`；ADR-0061 #100）。错误：400、401、403、404。

### #50 `GET /api/learn/stage-reports?childId&page&size`

权限 `learn:read`。当前用户的阶段汇总，按 `created_at DESC` 分页（§0.2）。错误：400、401、403。

### #51 `GET /api/learn/stage-reports/{id}`

权限 `learn:read`。错误：401、403、404。

### #59 `GET /api/learn/models`

权限 `learn:read`。返回可选模型（不含 base-url 与密钥）：

```json
{ "defaultModelId": "default",
  "items": [{ "id": "default", "label": "DeepSeek（deepseek-flash）",
              "textModel": "deepseek-flash", "visionModel": "deepseek-flash" }] }
```

### #61 `GET /api/learn/tasks/{taskId}/chapters`

权限 `learn:read`。只返回当前任务年级/学科/出版社/版本对应教材的章节（轻量 `LearnChapterView` 列表：含 id/parentId/ordinal/title/path/pageFrom/pageTo/knowledgePoints，`charCount=0`、`preview/content` 为空，不返回整章正文，ADR-0104）；
教材未导入时返回空数组。错误：401、403、404。

### #62 `POST /api/learn/tasks/{taskId}/images/{imageId}/analyze?modelId&purpose`

权限 `learn:write`。只识别指定图片，替换该图的 `source=MODEL` 标注，不影响其他图片与手工标注。
任务处于 `ANALYZING` 或该图 `analyzed=true`（已识别页不可再次点击）时返回 409；其余参数与 `#43` 一致。
识别后写该图 `analyzed_at`。错误：400、401、403、404、409。

### #78 `PATCH /api/learn/tasks/{taskId}/images/order`

权限 `learn:write`。识别前拖动图片页码排序（ADR-0093 任务 172）：请求体 `{ "imageIds": ["uuid", ...] }`
必须包含该任务全部图片且不重复；仅任务为 `PENDING`/`FAILED` 且没有任何图片已识别时允许，否则返回 409 CONFLICT；
按新顺序重写 `learn_task_image.ordinal`，后续整任务/单页识别按该页序执行；返回更新后的任务视图（与 `#36` 相同结构）。
错误：400（列表与任务图片不一致）、401、403、404、409。

### #63 `GET /api/learn/tasks/{taskId}/images/{imageId}/diagnostics`

权限 `learn:read`。返回 `LearnImageDiagnosticsView`：`markerCount/ocrBlockCount/droppedCount/ocrGroupCount/
candidateCount/pipelineNote/ocrBlocks/rawText`（原始文本最多 20000 字）。
`ocrBlocks` 每项为 `{x,y,w,h,text,type}`（type 自 V19/ADR-0082 起提供，旧数据缺省按 text）。
错误：401、403、404。

### #64 `GET /api/learn/tasks/{taskId}/document`

权限 `learn:read`。返回结构化完整试卷 `ExamDocument`（`version`、`pages[]`：imageId/ordinal/fileName/
decorations/intro/sections[]；section 含 id/title/kind(part|section)/partTitle/pageStart/pageEnd/shared/questions[]；
question 含 id/number/blocks，读取时派生 `pageOrdinal`（所属页）、`status`（WRONG/CORRECT/UNSURE 或 null，ADR-0091）与
`statusSource`（OVERRIDE 人工改判 / MODEL AI 判定 / MANUAL 手工标注）；block 含 id/kind/type/text/x/y/w/h/assetId，
另有 `originalText`（文字编辑前原文，可还原）与 `inline`（图片与相邻图片并排，ADR-0089）；`removedIds[]` 为全题集被移除的大题/题目/块 ID；
`statusOverrides[]` 为人工改判覆盖层（`{questionId, status, updatedAt}`，ADR-0091）；
跨页同一大题由 `pageStart/pageEnd` 记录并在读取时合并，ADR-0088）。
旧任务未保存文档时尝试从诊断 OCR 块回建；没有可回建内容返回空 pages；旧文档缺 ID 时按页内位置推导稳定 ID。
错误：401、403、404。

### #66 `PUT /api/learn/tasks/{taskId}/document/removed`

权限 `learn:write`。请求体 `{ "targetId": "uuid", "removed": true|false }`，`targetId` 为大题(section) ID、题目 ID 或块 ID。
只把 ID 写入 `learn_exam_document.document_json.removedIds`（ADR-0085 / ADR-0089），不删除原始 OCR 内容；返回更新后的
`ExamDocument`。题目/大题被移除后不影响完整试卷原文，全题集与打印过滤该项；块移除只影响文档展示。
错误：400、401、403、404（目标 ID 不属于该任务文档）。

### #77 `PUT /api/learn/tasks/{taskId}/document/question-status`

权限 `learn:write`。人工改判结构化小题的错题状态（ADR-0091），请求体
`{ "questionId": "uuid", "status": "WRONG"|"CORRECT"|"UNSURE"|null }`；`status` 为 null/空/`AUTO` 时清除人工覆盖并恢复自动判定。
只写 `document_json.statusOverrides`，不改写 OCR 原文；返回更新后的 `ExamDocument`（含派生 status）。
错误：400（非法状态）、401、403、404（题目 ID 不属于该任务文档）。

### #79 `PUT /api/learn/tasks/{taskId}/document/handwriting`

权限 `learn:write`。去手写单块保留原文/重新清洗（ADR-0095），请求体 `{ "blockId": "uuid", "restore": true|false }`；
`restore=true` 该块在去手写模式下显示原文，`false` 恢复去手写。只写 `document_json.handwritingRestoredIds`，不修改 OCR 原文；
返回更新后的 `ExamDocument`。错误：400、401、403、404（块 ID 不属于该任务文档）。

### #75 `PATCH /api/learn/tasks/{taskId}/document/blocks/{blockId}`

权限 `learn:write`。编辑结构化试卷单个内容块（ADR-0089），请求体可选字段：
`{ "text": "新文字", "inline": true|false, "move": "up"|"down", "restore": true|false }`。
修改 `text` 时首次编辑把原文保存到 `originalText`，`restore=true` 还原原文并清除 `originalText`；
`inline` 控制图片与相邻图片并排显示；`move` 在当前容器内上移/下移一块。返回更新后的 `ExamDocument`。
错误：400（move 非 up/down）、401、403、404（块 ID 不属于该任务文档）。

### #76 `POST /api/learn/tasks/{taskId}/document/blocks`

权限 `learn:write`。向大题资料（`containerId` 为 section ID）或小题（containerId 为 question ID）追加文字块（ADR-0089）。
请求体 `{ "containerId": "uuid", "afterBlockId": "uuid|null", "text": "..." }`，返回更新后的 `ExamDocument`。
错误：400、401、403、404（容器 ID 不属于该任务文档）。

### #73 `GET /api/learn/settings`

权限 `learn:configure`（仅 admin，由 Casbin 分配，ADR-0086 / ADR-0101 / ADR-0118）。返回全局设置
`{ "ocrRetries": 0|1|2, "recognizePromptExtra": "当前生效内容", "recognizePromptActiveId": "预设 id",
"recognizePromptPresets": [ { "id": "uuid", "name": "数学", "content": "..." } ] }`（默认 1 与空列表，对所有用户生效）。
旧数据只有单条提示词时自动合成为一条 `id=legacy` 的「默认提示词」。错误：401、403。

### #74 `PUT /api/learn/settings`

权限 `learn:configure`。请求体 `{ "ocrRetries": 0|1|2, "recognizePromptPresets": [{ "id", "name", "content" }],
"recognizePromptActiveId": "预设 id" }`（越界或缺失返回 400 VALIDATION_FAILED；兼容旧的单条 `recognizePromptExtra`），
持久化到 `learn_setting` 并返回更新后的设置：
- 预设最多 20 条，每条 `name ≤ 50` 字、`content ≤ 1000` 字，空内容预设会被忽略；`id` 为空/重复时自动生成；
- `recognizePromptActiveId` 必须匹配某条预设，否则回退第一条生效；无预设时为空串；
- 生效预设内容同步写入 `recognize_prompt_extra`（`recognizePromptExtra` 即生效内容），仅追加到视觉模型错题判定提示词，
  下次识别/重新识别生效；作业级专用提示词（#82）优先于此处全局设置。错误：400、401、403。

### #65 `GET /api/learn/tasks/{taskId}/assets/{assetId}`

权限 `learn:read`。返回 OCR 图片块裁剪出的 JPEG（Cache-Control private，必须带 Bearer）。
错误：401、403、404。

### #60 `GET /api/learn/tasks/units?gradeId=uuid`

权限 `learn:read`。按该年级绑定的教材根级章节返回单元选项（`unitNo` 1..99、`label`），
教材未导入或没有根级章节时返回空数组。错误：401、403、404。

### 天气分级规则与日报告警

`app.weather.rules-file` JSON 结构（v2）：

```json
{
  "version": 2,
  "defaults": {
    "temperature": {
      "high": { "LOW": 30, "MEDIUM": 35, "HIGH": 38, "CRITICAL": 40 },
      "low":  { "LOW": 10, "MEDIUM": 5, "HIGH": 0, "CRITICAL": -5 }
    },
    "precipitation": { "high": { "LOW": 5, "MEDIUM": 10, "HIGH": 20, "CRITICAL": 50 } }
  },
  "cities": {
    "chengdu": { "temperature": { "low": { "CRITICAL": 5 } } }
  }
}
```

- **高温**取 `观测值 >= 门限`，门限按 LOW → CRITICAL 单调递增；**低温**取 `观测值 <= 门限`，门限按 LOW → CRITICAL 单调不增（级别越高门限越低）。温度允许负值。
- **降水**只有高温方向，`>= 门限`，且门限不得为负；单位毫米，取 Open-Meteo `current.precipitation`，不作小时/日累计。
- 一次观测分别计算气温（高温/低温取较严重者）与降水等级，再取两者较高者；未命中任何门限为 `INFO`。
- `cities` 按方向浅合并到 `defaults`；未覆盖的城市使用默认值。`GET/PUT /api/weather/rules` 额外返回 `effective`（每个已注册城市的生效门限）。
- 兼容旧的扁平格式 `{ "temperatureC": {...}, "precipitationMm": {...} }`：视为默认高温/降水序列；保存时升级为 v2。

规则文件遵循 ADR-0020：仓库内 `classpath:weather-alert-rules.json` 是随镜像发布的默认配置；服务器使用 `/opt/triagedeck/weather/weather-alert-rules.json`（容器内 `/etc/triagedeck/weather/weather-alert-rules.json`）。该文件缺失、为空、是目录或不可读时，应用使用内置默认值并尽力写回一份；文件存在但内容非法（顶层非对象、未知指标、级别非法、门限不单调）时启动失败。

天气日报告警每个城市、每个 `Asia/Shanghai` 自然日一条，`eventCode=WEATHER_DAILY_<yyyyMMdd>`。每次有效观测更新其级别和最新 payload，级别跟随最新观测可升可降；payload 至少含 `weatherDate`、`observedAt`、`collectedAt`、`temperatureC`、`precipitation`、`precipitationUnit`、`severityThresholds`（兼容字段：默认高温/降水序列）、`effectiveThresholds`（该城市三方向生效门限）以及 `matchedTemperatureThreshold` / `matchedTemperatureDirection` / `matchedPrecipitationThreshold`。告警 message 形如 `天气日报：chengdu（2026-12-08），气温 9.0°C，当前降水 0.0mm，级别 MEDIUM（气温≤10.0°C / 降水≥10.0mm）`。其中 `observedAt` 是供应商声明的观测时间，`collectedAt` 是本系统实际采集时间；告警事件时间（`occurredAt`、`first_seen_at`、`last_seen_at`）使用 `collectedAt`。每日零点经 SYSTEM 清除前一日仍活动的天气日报告警。

## 4. 错误码

| `code` | HTTP | 触发场景 | `message` 示例 |
|---|---|---|---|
| `VALIDATION_FAILED` | 400 | 必填缺失、超长、枚举非法、时间跨度超限、未知排序参数 | `字段 type 不能为空` |
| `UNAUTHORIZED` | 401 | 无/过期/非法 token | `未认证或凭证已失效` |
| `ACCESS_DENIED` | 403 | 权限不足；或 handler 未标注 `@RequirePermission`（默认拒绝） | `无权执行 alert:clear` |
| `ALERT_NOT_FOUND` | 404 | 告警 id 不存在（活动与历史都没有） | `告警不存在` |
| `NOT_FOUND` | 404 | 路径不存在 / 二期未实现端点 | `资源不存在` |
| `ALREADY_CLEARED` | 409 | 重复清除 | `告警已被清除` |
| `EXPORT_TOO_LARGE` | 422 | 导出行数 > 50000 | `结果超过 50000 行，请缩小时间范围` |
| `AI_UNPARSEABLE` | 422 | 自然语言超出白名单能力 | `只能查：时间范围、严重级别、来源、关键字、处理人` |
| `AI_UNAVAILABLE` | 503 | 模型不可达/超时/熔断 | `AI 服务暂不可用，请稍后重试` |
| `INTERNAL_ERROR` | 500 | 未预期异常（不暴露细节） | `服务内部错误` |
| `METHOD_NOT_ALLOWED` | 405 | 方法不对 | `请求方法不被支持` |
| `RATE_LIMITED` | 429 | 留言超过频率限制 | `留言太频繁，请稍后再试` |

约定：新增错误码必须先改本表；`code` 一旦发布不改名（前端与测试依赖它）。

## 5. Casbin 字典与策略

### 5.1 obj / act 字典

| `obj` | 含义 | 允许的 `act` |
|---|---|---|
| `alert` | 告警资源 | `read`、`ingest`、`clear` |
| `audit` | 审计资源 | `read`、`read_raw`、`read_masked`、`export` |
| `casbin` | Casbin 策略管理 | `reload` |
| `ai` | AI 能力 | `briefing`、`query`、`digest`（二期） |
| `whoami` | 当前身份 | `read` |
| `_perm` | 权限调试端点 | `check` |
| `guestbook` | 登录用户留言 | `read`、`write` |
| `weather` | 天气配置 | `configure` |
| `learn` | 学习中心（教材/任务/标注/总结/设置） | `read`、`write`、`curate`、`configure` |

### 5.2 `model.conf`

```
[request_definition]
r = sub, obj, act

[policy_definition]
p = sub, obj, act

[policy_effect]
e = some(where (p.eft == allow))

[matchers]
m = r.sub == p.sub && r.obj == p.obj && r.act == p.act
```

### 5.3 `policy.csv`（完整，逐行）

```csv
p, admin,    alert,  read
p, admin,    alert,  clear
p, admin,    alert,  ingest
p, admin,    audit,  read
p, admin,    audit,  export
p, admin,    ai,     briefing
p, admin,    ai,     query
p, admin,    whoami, read
p, admin,    _perm,  check
p, operator, alert,  read
p, operator, alert,  clear
p, operator, audit,  read
p, operator, ai,     briefing
p, operator, ai,     query
p, operator, whoami, read
p, viewer,   alert,  read
p, viewer,   audit,  read
p, viewer,   ai,     briefing
p, viewer,   ai,     query
p, viewer,   whoami, read
p, service,  alert,  ingest
p, admin,    audit,  read_raw
p, operator, audit,  read_masked
p, viewer,   audit,  read_masked
p, admin,    casbin, reload
p, admin,    weather, configure
p, admin,    guestbook, read
p, admin,    guestbook, write
p, operator, guestbook, write
p, viewer,   guestbook, write
p, admin,    learn,   read
p, admin,    learn,   write
p, admin,    learn,   curate
p, learner,  learn,   read
p, learner,  learn,   write
```

- `service` 角色供设备/外部系统用：Keycloak confidential client `ingest-service` 的 service account 持有它。
- `read_raw`：返回原始字段，仅 admin 拥有。`read_masked`：返回脱敏字段，operator / viewer 拥有。`read`：列表入口门禁，三个角色均拥有。
- `casbin:reload`：仅 admin 可调用 `POST /api/admin/casbin/reload` 重载外部策略文件。
- `weather:configure`：仅 admin；前端的天气门限与手动采集入口依赖它。
- `guestbook:read`：仅 admin；`guestbook:write`：admin / operator / viewer（guest 的 realm 角色就是 viewer）。这是 guest「只读」的唯一例外，范围仅限 append-only 留言表（ADR-0035）。
- `learn:read` / `learn:write`：`learner`（自助注册的默认角色）与 admin；**guest/viewer 无 learn 权限**，游客不能进入学习中心。
  `learn:curate`（教材导入/删除）仅 admin（ADR-0037 §1）；`learn:configure`（学习中心全局设置，ADR-0086）仅 admin。
- 新增 obj / act 必须同时改 `PermissionService.ACTIONS` 白名单，否则即使策略文件允许也会被判 403。
- `viewer` 无 `alert:clear`、无 `audit:export`（US-A3/US-C4 的最小权限解释）。
- 演示「改配置即改行为」（US-A5）：给 `viewer` 加 `p, viewer, alert, clear` 后重启，`#12` 由 `false` 变 `true`，`#4` 由 403 变 200。

## 6. 脱敏与白名单

### 6.1 `audit_event.detail` 允许的键（白名单）

| 键 | 类型 | 出现场景 | 内容约束 |
|---|---|---|---|
| `path` | string | APP 路径 | **模板化路径**（`/api/alerts/{id}/clear`），不含真实 id |
| `method` | string | APP 路径 | `GET/POST/...` |
| `reason` | string | 清除 | 只存**长度**（如 `{"reasonLength":24}`），不存原文 |
| `errorClass` | string | FAILED | 异常类名，不含 message/堆栈 |
| `alert` | object | ALERT_CLEARED | `severity, source, type, resourceId, eventCode, occurrenceCount, messageExcerpt` |
| `messageExcerpt` | string | 同上 | `message` 前 120 字，**去换行** |
| `clientId` | string | KEYCLOAK LOGIN | Keycloak 事件里的 `clientId` |
| `error` | string | KEYCLOAK LOGIN_FAILED | Keycloak 事件 `error`（如 `invalid_user_credentials`） |
| `eventType` | string | KEYCLOAK | 原始 `type` |
| `requestedObj` / `requestedAct` | string | ACCESS_DENIED | 越权时请求的 `obj`/`act` |
| `guardrail` | string | AI | 如 `evidence_dropped`（只记事实，不记模型原文） |

**禁止出现的键**：`token`、`access_token`、`refresh_token`、`authorization`、`password`、`secret`、`body`、`payload`、`requestBody`、`ip`（完整）、`headers`。
写审计前必须过一遍 `AuditDetailSanitizer`（键名黑名单 + 值长度上限 500 + 去换行）；单测覆盖黑名单命中即剔除（US-C5）。

### 6.2 IP / 网段脱敏

| 输入 | 输出 |
|---|---|
| `10.20.3.77` | `10.20.3.0/24` |
| `192.168.100.5` | `192.168.100.0/24` |
| `2001:db8:abcd:12::1` | `2001:db8:abcd:12::/64` |
| `null` / 空 | `null` |
| 非法格式 | `null`（丢弃，不落库、不记原值） |

- 取 IP 的顺序：`X-Forwarded-For` 第一段（若配置信任代理）→ `request.getRemoteAddr()`。
- **日志里永远不打印完整 IP**；只允许打印脱敏后的网段，或干脆不打印。
- 单测：4 类输入各一条，外加「detail 中不存在原始 IP 字符串」。

### 6.3 Kafka 消息体

**`AlertIngestedMessage`**（topic `alert.ingested`）

```json
{ "source":"payment-api", "type":"5xx", "resourceId":"pay-01", "eventCode":"RULE_503",
  "severity":"CRITICAL", "message":"HTTP 503 连续 12 次",
  "occurredAt":"2026-11-23T02:00:00Z", "payload":{ } }
```

- 与 `#5` 请求体字段**完全一致**（同一个 `IngestCommand`）；`key` = fingerprint。
- 非法 JSON / 字段非法 → 重试 2 次后进 `alert.ingested.dlt`（原消息体保留，便于排查）。

**`AlertClearedMessage`**（topic `alert.cleared`）

```json
{ "alertId":"…uuid…", "fingerprint":"…", "severity":"CRITICAL", "source":"payment-api",
  "type":"5xx", "resourceId":"pay-01", "occurrenceCount":12,
  "clearedAt":"2026-11-23T02:10:00Z", "clearedBy":"zhangwei" }
```

- `key` = `alertId`；只在主事务提交后发出（§5.3）。
- notify 消费后写 `notification` 一行（`channel=LOG`、`payload` = 本消息体副本）。

#
**`WeatherObservationMessage`**（topic `weather.observation`，由 `platform` 的版本化观测 envelope 定义）

```json
{ "version":"1.0", "source":"OPEN_METEO", "locationKey":"chengdu",
  "collectionId":"obs-20261205-001", "collectedAt":"2026-12-05T02:00:00Z",
  "observedAt":"2026-12-05T01:55:00Z",
  "payload":{ "temperatureC":38.2, "precipitation":1.2,
    "temperatureUnit":"celsius", "precipitationUnit":"mm" } }
```

- `version`：envelope 版本，契约变更时递增；
- `source`：稳定供应商标识，如 `OPEN_METEO`；
- `locationKey`：配置中的稳定地点 key；
- `collectionId`：唯一采集轮次标识，用于逻辑幂等（同一 collectionId 重复发布不重复写入）；
- `collectedAt`：采集/发布时间（UTC）；
- `observedAt`：供应商声明的观测时间（UTC）；
- 天气日报告警的事件时间（`occurredAt`）使用 `collectedAt`；`observedAt` 保留在告警 payload 中用于溯源，避免供应商时间粒度粗于采集周期时出现重复时间点；
- `payload`：有界 JSON 对象，仅保留规则与排查需要的字段，序列化后 ≤ 64KB；
- 非法消息进入 `weather.observation.dlt`。

## 6.4 日志白名单

允许：`action`、`alertId`、`actor`、`outcome`、`code`、`traceId`、`topic`、`partition`、`offset`、`count`、`durationMs`、`clientNet`（脱敏后）。
禁止：token、Authorization 头、请求体/响应体、密码、完整 IP、SQL 参数值、模型 prompt 全文。
统一格式：`log.info("action={} alertId={} traceId={}", ...)`。

### 6.5 审计列表按动作脱敏（#6）

| 字段 | `read_raw`（admin） | `read_masked`（operator / viewer） | 说明 |
|---|---|---|---|
| `id` | 原样 | 原样 | 非敏感 |
| `occurredAt` | 原样 | 原样 | 需要时间线 |
| `actor` | 原样 | 原样 | demo 需要看到"谁操作了" |
| `actorType` | 原样 | 原样 | 非敏感 |
| `action` | 原样 | 原样 | 非敏感 |
| `targetType` | 原样 | 原样 | 非敏感 |
| `targetId` | 原样 | **截断** | 保留前缀段 + `…`，不完整返回 |
| `outcome` | 原样 | 原样 | 非敏感 |
| `source` | 原样 | 原样 | 非敏感 |
| `clientNet` | 原样 | **移除（null）** | 暴露管理员网段 |
| `traceId` | 原样 | **移除（null）** | 可能串联内部链路 |
| `detail` | 原样 | **脱敏** | 保留 §6.1 白名单键，敏感值截断或置 null；不凭空新增 `ipAddress`/`sessionId`/`userId` |

- 实现方式：白名单构造，非 `read_raw` 的调用方走 `AuditMaskingService.mask()`；字段名与结构不变，仅部分值被置 `null` 或截断。
- 角色与动作绑定下沉到 `policy.csv`，代码不硬编码角色名。

## 7. 前端类型生成与契约校验

### 7.1 生成命令（`openapi-typescript` 已在依赖白名单）

从 `frontend/` 执行：

```bash
npx openapi-typescript ../docs/api/openapi.yaml -o src/shared/api/schema.d.ts
```

- 生成物**提交进仓库**，`npm run typecheck` 才能独立于后端通过。
- 手写接口类型 = 违规（AGENTS §5）；`any` / `@ts-ignore` = 违规（AGENTS §2.1.11）。
- 运行期对齐（额外保险）：T13 用 `curl -s localhost:8080/v3/api-docs > /tmp/api-docs.json`，与 `docs/api/openapi.yaml` 对比路径集合与字段名集合，差异必须为空或已在 `§8 变更记录` 说明。

### 7.2 `openapi.yaml` 的地位

- 它是 `§3` 的机器可读镜像；**语义以本文件 §3 为准**，`openapi.yaml` 只做类型与 mock 载体。
- 修改顺序：本文件 §3 → `openapi.yaml` → 重新生成 `schema.d.ts` → 前端编译。

## 8. 变更记录

| 版本 | 日期 | 变更 | 关联 ADR |
|---|---|---|---|
| v1.0 | 2026-11-23 | 首版：7 表逐列、12 路径、11 错误码、Casbin 策略、fingerprint 规范、脱敏白名单 | 0001–0010 |
| v1.1 | 2026-12-04 | `audit` 资源新增 `read_raw`、`read_masked`，新增 `casbin:reload`；新增外部策略目录与热加载接口；审计列表按动作脱敏 | 0013 |
| v1.2 | 2026-12-05 | 新增天气观测表 `weather_observation`（`collectionId` 幂等 + 快照）、平台观测 envelope `WeatherObservationMessage`、Kafka `weather.observation` topic 与 DLT、天气采集配置键；B7 增加天气自动恢复受限例外 | 0016 |
| v1.3 | 2026-12-06 | 天气门限 JSON 配置、每日每城单条告警、Asia/Shanghai 日切 SYSTEM 清除、天气日报 payload 规则 | 0018 |
| v1.4 | 2026-12-07 | `app.weather.coordinates` 城市坐标配置；`POST /api/weather/locations` 支持可选 `latitude`/`longitude`；`POST /api/weather/collect` 返回 `succeeded`/`failed`/`failures` 并回退 `app.weather.locations` | 0016、0017 |

> 后续任何字段/枚举/错误码变更都必须在 `01` 中留 **ADR**，并在本表追加一行；否则视为不合格产出。

