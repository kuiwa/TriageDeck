# ADR-0011 告警摄入入口 Kafka / Redis 可切换

## 状态
已决策

## 背景
Kafka 单节点内存占用高；告警 demo 量级小，Redis 足够且运维更轻。需要保留现有 Kafka 逻辑，同时新增 Redis 实现，通过配置切换。

## 决策
在 `platform` 新增 `IngressChannel` 抽象接口；`alert` 模块分别提供 `KafkaIngressChannel`（保留原有 `@KafkaListener` 逻辑）与 `RedisIngressChannel`（`StringRedisTemplate` + BLPOP + SETNX 短期去重）；通过 `app.alert.ingress.mode` 条件注解切换，默认 `kafka`。

## 约束
- 不改 DDL、`alert_event.ingress` 仍记 `Ingress.KAFKA`；
- Redis 侧不手写 `RedisTemplate`/`Lettuce` bean，用 Spring Boot 自动配置；
- `alert.cleared → notify` 链路保持 Kafka，不动。

## 后果
正面：两套实现物理分开，切换只需改一行配置；Redis 模式下 Kafka 可关闭，节省内存。
负面：两套幂等逻辑分别维护（Kafka 用 DB `(group, topic, partition, offset)`；Redis 用内容哈希 SETNX）。
