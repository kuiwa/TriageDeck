# Plan：告警摄入入口 Kafka / Redis 可切换改造

**文件路径**：`docs/plan/redis-alert-switch.md`  
**关联模块**：`platform`、`alert`（`notify` 本次不动）  
**是否改 DDL**：否  
**是否新增依赖**：是（`spring-boot-starter-data-redis`，已获用户确认）  
**模式**：Act（直接执行）

---

## 1. 背景与目标

| 项 | 内容 |
|---|---|
| 问题 | Kafka 单节点内存占用高；告警 demo 量级小，Redis 足够，且运维更轻 |
| 目标 | 保留现有 Kafka 代码逻辑**不变**；新增 Redis 实现；通过一行配置在两套间切换 |
| 代码质量要求 | 抽象接口，Kafka 与 Redis 两套实现**物理分开**，不揉在一起；方日后学习与对比 |
| 范围边界 | 仅改造 **摄入入口 `alert.ingested`**（HTTP 与队列走同一业务 service）；`alert.cleared → notify` 链路保持 Kafka，本次不动（遵循 AGENTS §2.1.10 不顺手重构/加功能） |

---

## 2. 现状调研（已读代码，无需再找）

现有链路（仅摄入入口）：

```
外部设备/模拟器
   └─ Kafka topic `alert.ingested`
         └─ AlertIngestListener (@KafkaListener, alert.kafka)
               └─ AlertKafkaConsumerService (@Transactional)
                     ├─ ProcessedEventStore.tryMark(...)  // DB 幂等：processed_event(group, topic, partition, offset)
                     └─ AlertIngestService.ingest(cmd, Ingress.KAFKA)  // upsert fingerprint + 写 alert_event
```

关键类与位置：
- `alert/src/main/java/.../kafka/AlertIngestListener.java`
- `alert/src/main/java/.../kafka/AlertKafkaConsumerService.java`
- `alert/src/main/java/.../service/AlertIngestService.java`
- `platform/src/main/java/.../event/DomainEventBus.java`（KafkaTemplate，仅用于 `alert.cleared` 出站，本次不动）
- `platform/src/main/java/.../kafka/ProcessedEventStore.java`（DB 幂等台账）

现状确认：仓库**无任何 Redis 代码、无 Redis 依赖**。


---

## 3. 设计方案

### 3.1 抽象边界：在 `platform` 新增 `IngressChannel` 接口

理由：`platform` 无业务依赖（AGENTS §3），`alert` 与 `notify` 都依赖它，适合放跨模块的通信抽象，且不违反跨模块 import 规则。

```java
// platform/src/main/java/com/triagedeck/platform/ingress/IngressChannel.java
package com.triagedeck.platform.ingress;

import java.util.function.Consumer;

/**
 * 告警消息入口通道抽象。
 * 消费端只关心「收到字符串载荷」，不关心底层是 Kafka topic 还是 Redis list/stream。
 * Kafka 与 Redis 各自实现，互不可见，通过 app.alert.ingress.mode 切换。
 */
public interface IngressChannel {
    String type();                                     // "kafka" | "redis"
    void subscribe(Consumer<String> onMessage);       // 启动消费，收到原始字符串载荷
    default void start() {}
    default void stop() {}
}
```

```java
// platform/src/main/java/com/triagedeck/platform/ingress/IngressChannelType.java
package com.triagedeck.platform.ingress;

public enum IngressChannelType {
    KAFKA, REDIS
}
```

### 3.2 Kafka 实现（`alert.kafka`，保留现有逻辑，仅加条件注解）

- 新建 `KafkaIngressChannel`（@Component，`@ConditionalOnProperty("app.alert.ingress.mode=kafka", matchIfMissing = true)`）。
- 内部保留现有 `@KafkaListener(topic = "${app.kafka.topics.ingested}", groupId = "${...}")`，收到消息后调用现有 `AlertKafkaConsumerService.handle(topic, partition, offset, payload)`，**代码逻辑零改动**。
- 幂等：继续用 DB `processed_event`（现有逻辑不动）。
- 原有 `AlertIngestListener` 加上 `@ConditionalOnProperty(...mode=kafka)`，或重构为委托 `KafkaIngressChannel`，避免两个 Kafka 监听器重复消费。

### 3.3 Redis 实现（`alert.redis`，新建）

- 新建 `RedisIngressChannel`（@Component，`@ConditionalOnProperty("app.alert.ingress.mode=redis")`）。
- 依赖 Spring Boot 自动配置的 `StringRedisTemplate`（**不手写 RedisTemplate/Lettuce bean**，遵循 AGENTS §2.1.7 精神：用自动配置 + `application.yaml`）。
- 启动后在虚拟线程中循环 `BLPOP <listKey> <timeout>` 阻塞读取（教学友好，比 Stream/XREADGROUP 更简单；二期可改 Stream）。
- 收到 payload 后：
  1. **Redis 侧短期去重**：`SETNX alert:ingest:seen:<sha256(payload)> EX <ttl>`，命中则跳过并日志，防同一条消息被重复投递导致瞬时重复计数；
  2. 调用现有 `AlertIngestService.ingest(normalizedCmd, Ingress.KAFKA)` 执行业务去重与 upsert（`ingress` 字段 v1 统一记为 `KAFKA`，表示「队列摄入」，**不碰 DDL CHECK 约束**；如需未来区分 Redis 来源，二期再改 DDL + ADR）。
- 幂等键 TTL 可配（`app.alert.redis.dedupe-ttl`，默认 5 分钟）。

> 两套幂等不同：Kafka 用 DB `(group, topic, partition, offset)`；Redis 用 Redis SETNX + 内容哈希。这是两套实现的**固有差异**，分别封装在各自实现类里，不上升到共享接口，避免过度设计（AGENTS §2.3）。

### 3.4 切换方式（无需改代码、无需重新 build 镜像）

`app.alert.ingress.mode` 遵循 Spring Boot relaxed binding，**环境变量 `APP_ALERT_INGRESS_MODE` 可直接覆盖**，优先级高于 `application.yaml`：

| 环境变量 | 值 | 效果 |
|---|---|---|
| `APP_ALERT_INGRESS_MODE` | `kafka`（默认） | 启用 Kafka 入口，保持现有行为 |
| `APP_ALERT_INGRESS_MODE` | `redis` | 启用 Redis 入口，走 `BLPOP` + `SETNX` 短期去重 |

**不需要为 Kafka 和 Redis 构建两个镜像。** 同一个 jar/docker 镜像即可，通过启动时注入的环境变量切换：

```bash
# Kafka 模式（默认，可不传）
docker compose run -e APP_ALERT_INGRESS_MODE=kafka app

# Redis 模式（无需改 application.yaml，无需重新 build）
docker compose run -e APP_ALERT_INGRESS_MODE=redis app
```

> Redis 模式下，请确保应用能连到 Redis：可通过 `spring.data.redis.host` / `spring.data.redis.port` 环境变量指定 Redis 地址，或在 `docker-compose.yml` 中为 `app` 补一个 `redis` 服务。

### 3.5 契约与 ADR 变更


| 变更 | 位置 | 备注 |
|---|---|---|
| 新增 ADR-0011 | `docs/adr/0011-...md` | 记录 Kafka/Redis 可切换决策 |
| 新增配置键 | `02b-contract.md §0.6` | `app.alert.ingress.mode`、`app.alert.redis.*` |
| DDL | 无 | 不改表、不改列、不改 CHECK 约束 |
| Java enum `Ingress` | 无 | v1 统一记 `Ingress.KAFKA`，不新增 REDIS 值，避免改 DDL |


---

## 4. 文件改动清单（不含生成的测试/日志）

### 新建文件
| 路径 | 内容 |
|---|---|
| `platform/src/main/java/com/triagedeck/platform/ingress/IngressChannel.java` | 接口：`type()`、`subscribe(Consumer<String>)` |
| `platform/src/main/java/com/triagedeck/platform/ingress/IngressChannelType.java` | 枚举 `KAFKA / REDIS` |
| `alert/src/main/java/com/triagedeck/alert/kafka/KafkaIngressChannel.java` | Kafka 实现，`@ConditionalOnProperty(mode=kafka)` |
| `alert/src/main/java/com/triagedeck/alert/redis/RedisIngressChannel.java` | Redis 实现，`@ConditionalOnProperty(mode=redis)`，`BLPOP` + `StringRedisTemplate` |
| `alert/src/test/java/com/triagedeck/alert/redis/RedisIngressChannelTest.java` | Redis 实现单测（mock StringRedisTemplate） |
| `docs/adr/0011-alert-ingress-kafka-redis-switch.md` | ADR 决策记录 |

### 改造文件
| 路径 | 改动 |
|---|---|
| `alert/src/main/java/com/triagedeck/alert/kafka/AlertIngestListener.java` | 加 `@ConditionalOnProperty(name = "app.alert.ingress.mode", havingValue = "kafka", matchIfMissing = true)`，避免与 `KafkaIngressChannel` 重复监听 |
| `gradle/libs.versions.toml` | 新增 `spring-boot-starter-data-redis` 坐标 |
| `alert/build.gradle.kts` | 添加 `spring-boot-starter-data-redis` 依赖 |
| `app/src/main/resources/application.yml`（或 `.yaml`） | 新增 `app.alert.ingress.mode`、`app.alert.redis.*` |
| `docs/02b-contract.md §0.6` | 新增配置键说明 |

### 不动的文件（明确列出，防止误改）
- `platform/.../DomainEventBus.java`、`ProcessedEventStore.java`、`KafkaErrorHandlingConfig.java`
- `notify/` 全部（`alert.cleared → notify` 保持 Kafka）
- `alert/.../service/AlertIngestService.java`、`alert/.../repo/`（业务去重逻辑不动）
- DDL `V1__init.sql`（不改）

---

## 5. 依赖变更（已获用户确认）

| 依赖 | 用途 | 版本来源 |
|---|---|---|
| `spring-boot-starter-data-redis` | Redis 客户端（Lettuce），Spring Boot 3.5.0 管理版本 | `gradle/libs.versions.toml` |
| Testcontainers `GenericContainer(redis)` | Redis 集成测试镜像 | testcontainers core 已在 |

---

## 6. 测试计划

| 类型 | 用例 | 覆盖 | 断言 |
|---|---|---|---|
| 单测 | `IngressChannelType` 枚举取值 | 基础 | `KAFKA.type()="kafka"` 等 |
| 单测 | `RedisIngressChannelTest` | Redis 实现 | `SETNX` 命中则跳过；未命中则调用业务 service；BLPOP 被调用 |
| 集成 | `RedisIngressIT`（Testcontainers Postgres + Redis） | 端到端 | 10 条相同 fingerprint → `alerts_active` 1 行、`occurrence_count=10`；重复 payload 被 Redis 去重后不重复计数 |
| 集成（现有） | `:alert:test` 中的 Kafka IT | 回归 | Kafka 模式下现有行为不变 |
| ArchUnit | `AlertArchTest` / `PlatformArchTest` | 分层 | `alert` 不依赖 `audit/ai/notify`；`platform` 不依赖业务模块 |

验收命令：
```bash
./gradlew :platform:test :alert:test
```

---

## 7. 验收标准（Definition of Done）

1. `./gradlew :platform:test :alert:test` 全部绿。
2. `mode=kafka` 时，行为与改造前完全一致（现有 IT 继续通过）。
3. `mode=redis` 时，10 条相同指纹告警合并为 1 行且 `occurrence_count=10`，业务语义与 Kafka 模式一致。
4. 两套实现代码在不同包/类，无 `if (mode.equals("redis"))` 这类混杂判断；切换只靠 Spring `@ConditionalOnProperty` + 配置。
5. 不改 DDL、不改已有测试断言、不新增未经确认的依赖。

---

## 8. 风险与约束（AGENTS.md 对应）

| 约束 | 对本 Plan 的影响 |
|---|---|
| §2.1.1 不许新增依赖 | `spring-boot-starter-data-redis` 已获用户确认 |
| §2.1.7 不许手写 `ProducerFactory`/`KafkaTemplate` bean | Redis 侧同样**不手写** `RedisTemplate`/`LettuceClientConfiguration`，用 Spring Boot 自动配置 |
| §2.1.2 不许改 DDL | v1 不改 `alert_event.ingress` CHECK 约束，Redis 与 Kafka 统一记 `Ingress.KAFKA` |
| §2.1.10 不许顺手重构/加功能 | `alert.cleared → notify` 链路不动；不顺带把 Redis 用到清除通知 |
| §2.3 抽象判据 | `IngressChannel` 抽象是因为「同一行为（消费字符串消息）在 Kafka/Redis 两处出现」，调用方更短，符合抽象准则 |

---
