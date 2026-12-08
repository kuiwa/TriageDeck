# ADR-0026 官网技术栈准确性修正与通用告警源说明

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`frontend/src/landing` 首页技术栈弹窗与核心能力卡片、`zh/en landing` 文案
- 依赖：ADR-0011（Kafka/Redis 双入口）、ADR-0016（天气来源与可扩展性）、ADR-0024（域名入口）

## 背景

官网首页（`/landing/index.html`）的技术栈弹窗用于展示实现细节，但存在三处与仓库事实不一致：

1. **Docker Compose 缺少 Redis**：实际 `docker-compose.yml` 启了 postgres、kafka、redis、
   keycloak、app 五个服务，弹窗与代码片段只展示四个（且片段缺 redis）。访客会误以为
   告警读缓存不依赖 Redis。
2. **Kafka 分区示意失真**：弹窗画出 P0/P1/P2 三个分区，但 `docker-compose.yml` 的
   `kafka-init` 和 `scripts/create-kafka-topics.sh` 都以
   `--partitions 1 --replication-factor 1` 创建全部 topic；生产者虽带 key
   （fingerprint / location），单分区下全部落到 P0；`@KafkaListener` 也未设置并发。
3. **核心能力只讲天气**：天气是当前唯一内置数据源，但告警模型本身是通用的（同一套
   门限、分诊、审计、过期策略），可以接股票等定时或实时数据源。首页没有表达这一点。

## 决策

### 1. Compose 弹窗补齐 Redis

- `COMPOSE_SERVICES` 增加 `redis`（healthy），与真实编排一致，容器数 4 → 5。
- `stackDetails.ts` 的 Docker Compose 片段增加 `redis: image: redis:7-alpine` 与
  `app.depends_on.redis: { condition: service_healthy }`。
- 中英文 caption 由「四个容器」改为「五个容器」。

### 2. Kafka 弹窗按单分区事实展示

- 分区列表只保留 `P0`；consumer group 改为实际的 `triagedeck-weather-ingest`。
- caption 说明：当前每个 topic 单分区（`partitions=1`），按 key 保序消费；处理失败不提交
  位点并转入 `*.dlt`；需要并行时再调大分区数并提高监听并发。
- 最终答复中补充问答：目前没有实际分区；单分区对当前量级足够；扩容路径为
  `KAFKA_TOPIC_PARTITIONS` / `kafka-init --partitions N` + listener concurrency。

### 3. 核心能力新增「告警源可扩展」

- 第 7 张卡片，中英文文案：
  - 中文：天气只是当前接入的一个来源；同一套门限、分诊与审计模型可接入定时或实时
    数据源（如股票行情），告警门限由配置文件与运行时管理页维护。
  - 英文：对应表达。
- 沿用现有 `.landing-grid`，不新增 CSS。

## 契约/代码改动清单

- `frontend/src/landing/StackPreviewView.tsx`：Compose 服务列表、Kafka 单分区预览。
- `frontend/src/landing/stackDetails.ts`：Compose 代码片段补 Redis。
- `frontend/src/landing/LandingApp.tsx`：新增第 7 张能力卡。
- `frontend/src/shared/i18n/messages/{zh,en}/landing.ts`：新增/更新文案。
- 后端、Compose 编排、OpenAPI 无改动。

## 测试计划

1. `cd frontend && npm run build` 通过。
2. `npx vite preview` 打开 `/landing/index.html`：
   - Compose 弹窗显示 postgres / keycloak / kafka / redis / app 五个服务；
   - Kafka 弹窗只有 P0，group 为 `triagedeck-weather-ingest`；
   - 核心能力出现 7 张卡，中英文切换文案完整。
3. 对照 `docker-compose.yml` 与 `scripts/create-kafka-topics.sh` 核对文案无夸大。

## 替代方案

- **保留三分区示意作为「未来扩展」**：会继续误导访客，且与当前部署不符。
- **不在首页强调通用性**：实现上天气只是适配器，隐藏这一点会低估告警模块的复用价值。

## 后果

- 正面：官网描述与仓库实现一致；访客能理解告警源的通用性。
- 负面：Kafka 弹窗视觉信息量减少（单分区），但准确性优先。
- 回滚：纯前端静态内容，还原对应提交即可。

## 提交记录

- `03de887` enhance(landing): 补齐 Redis、修正 Kafka 分区并新增通用告警源 (15/16/17) [ai-generated]
