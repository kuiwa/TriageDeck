# 架构总览文档（2026-12-09）

- 给模型读了什么：`.local/prompt.md`（任务 29）、`AGENTS.md`、`docs/02-design.md`、`docs/02b-contract.md §0.3/§0.6`、`docs/db/schema-v1.md` 与 `V1__init.sql`/`V2__weather_observation.sql`、7 个模块的 `src/main/java` 类清单、`docker-compose.yml`、`compose.server.yml`、`deploy/nginx/*.conf`、`frontend/src` 结构、`security`/`audit`/`alert` 关键服务实现。
- 一次通过还是返工：先写后校正一轮。初稿把清除链路写成「追加 alert_event」，核对 `AlertClearService` 与 `CLEAR_SQL` 后改为「insert 历史 + delete 活动」；ER 图字段按迁移脚本修正（`partition_no`/`record_offset`、`collection_id`、`cleared_by`）。
- 人工改了哪里：暂无。文档为新增 `docs/architecture-overview.md`，并在 `README.md`、`docs/00-index.md` 增加入口；无代码改动。
