# UI 与天气增强（2026-12-08）

- 给模型读了什么：`.local/prompt.md`、`AGENTS.md`、`docs/02b-contract.md §2.8/§3`、`docs/api/openapi.yaml`、`docs/lld/02-alert.md`、`alert` 模块天气/告警源码、`frontend/src` 告警/审计/landing/auth 源码、`docker-compose.yml`、`application.yaml`。
- 一次通过还是返工：多轮返工。测试因构造器签名与 v2 落盘格式变化失败 2 次，均已按新契约修正断言；前端 `MockApp` 属性、条件 hook、`en` 错误消息语法各修 1 次；全量 `./gradlew build` 与 `npm run build` 最终通过。
- 人工改了哪里：暂无（提交前由人工复核）。契约变更见 ADR-0021/0022；`WEATHER_REGISTRY_FILE` 需在部署环境指向可写目录。
