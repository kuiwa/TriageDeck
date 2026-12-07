# 天气动态配置与手动拉取实施（ADR-0017）

- 本任务给模型读了什么：AGENTS.md、docs/02b-contract.md（§3 路径契约、§5.1 Casbin 字典）、docs/adr/0016、docs/adr/0017、alert 模块现有天气代码（WeatherCollector/OpenMeteoAdapter/WeatherProperties）及平台 RequirePermission、ApiError、TraceIds。
- 一次通过还是返工几次：返回修复 1 次。第 1 次编译因 `ObjectMapper.writeValueAsString` 抛受检异常 `JsonProcessingException` 未捕获失败；修复后 :alert:compileJava :app:compileJava 全通过，:alert:test 全量通过（含新增 WeatherConfigControllerTest 3 用例、WeatherConfigServiceTest 5 用例及既有测试无回归）。
- 人工改了哪里：无。全部由模型生成，经本地编译与单元测试验证；未跑 Testcontainers 集成测试（留给 CI/下一轮）。

## 2026-12-07 补丁：前端 NO_TOKEN 与采集结果真实化

- 本任务给模型读了什么：AGENTS.md、frontend `App.tsx`/`WeatherPage`/`WeatherRulesPanel`/`WeatherCollectPanel`/`useWeatherRules`/`useWeatherCollect`/`apiClient`、alert `WeatherConfigController`/`WeatherCollector`/`WeatherConfigService`/`OpenMeteoAdapter`/`WeatherProperties`、`docs/02b-contract.md` #14/#15、`docs/api/openapi.yaml`、`docs/ops/cd-deployment.md`。
- 一次通过还是返工几次：返工 2 次。第 1 次测试编译因 `effectiveLocations(List)` 传 `Set` 失败；第 2 次 `WeatherCollectorTest` 因裸 `ObjectMapper` 无法序列化 `Instant` 全城市失败。修复后 `./gradlew :alert:test` 全量通过（含新增 `LocationCoordinatesTest`、`WeatherCollectorTest`），`cd frontend && npm run build` 通过。
- 人工改了哪里：无。契约变更（`/weather/collect` 返回 `succeeded`/`failed`/`failures`、`/weather/locations` 支持坐标）已按用户确认执行，并同步 openapi、`schema.d.ts`、`02b-contract.md` v1.4、`.env.example`、部署文档。
