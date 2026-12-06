# 天气数据源采集实施（阶段 0 契约 + 阶段 1 代码，ADR-0016）

- 本任务给模型读了什么：AGENTS.md、docs/00-index.md、docs/03-scope-v1.md、docs/02b-contract.md、docs/02-design.md、docs/adr/0009、docs/adr/0010、docs/adr/0016、docs/lld/02-alert.md、docs/traceability.md、docs/db/schema-v1.md、docs/ai-tasks.md；代码层读了 alert 与 platform 模块现有摄入（AlertIngestService/AlertKafkaConsumerService/ProcessedEventStore）、清除（AlertClearService/AlertHistoryRepository）、Kafka 幂等、契约 DTO（AlertIngestedMessage）及组件扫描范围（TriageDeckApplication @SpringBootApplication com.triagedeck）。
- 一次通过还是返工几次：返回修复 2 次。第 1 次编译因 Fingerprint.of 返回 record 需 .value()、WeatherObservationRepository 缺 import java.util.List 失败；第 2 次编译因 OpenMeteoAdapter RestTemplateBuilder 超时 API 及 Jackson readTree 受检异常未捕获失败；修复后 :platform:compileJava :alert:compileJava :app:compileJava :app:compileTestJava 全通过，:alert:test --tests WeatherKafkaConsumerServiceTest 6 用例全绿。
- 人工改了哪里：无。全部由模型生成，经本地编译与单元测试验证；未跑 Testcontainers 集成测试（需 Docker 拉镜像，留给 CI/下一轮）。
