# 天气动态配置与手动拉取实施（ADR-0017）

- 本任务给模型读了什么：AGENTS.md、docs/02b-contract.md（§3 路径契约、§5.1 Casbin 字典）、docs/adr/0016、docs/adr/0017、alert 模块现有天气代码（WeatherCollector/OpenMeteoAdapter/WeatherProperties）及平台 RequirePermission、ApiError、TraceIds。
- 一次通过还是返工几次：返回修复 1 次。第 1 次编译因 `ObjectMapper.writeValueAsString` 抛受检异常 `JsonProcessingException` 未捕获失败；修复后 :alert:compileJava :app:compileJava 全通过，:alert:test 全量通过（含新增 WeatherConfigControllerTest 3 用例、WeatherConfigServiceTest 5 用例及既有测试无回归）。
- 人工改了哪里：无。全部由模型生成，经本地编译与单元测试验证；未跑 Testcontainers 集成测试（留给 CI/下一轮）。
