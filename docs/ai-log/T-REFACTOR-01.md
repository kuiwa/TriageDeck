# T-REFACTOR-01 执行记录（S1：目录与包名对齐）

- 本任务给模型读了什么：`AGENTS.md`（§2 硬约束、§3 模块与依赖、§5 代码约定）、`docs/02b-contract.md`（Java 包根约定）、`docs/ai-tasks.md`（任务模板 A/B）、仓库实测结构（106 个 Java 文件中 70 个目录与 `package` 不一致；0 个 `@Entity`）。
- 一次通过还是返工几次：代码改动一次完成（`git mv` 70 个文件，`git diff -M --stat` = 0 增 0 删）；构建返工 2 次，原因均为 Gradle build cache（`org.gradle.caching=true`）在整目录搬迁后命中旧条目、`platform` 产出空 jar；清掉旧缓存后标准 `./gradlew clean build` 通过（`BUILD SUCCESSFUL in 1m 58s`，47 tasks）。
- 人工改了哪里：无（纯移动，未改任何源码内容，未改 DDL、未加依赖）。

## 迁移清单（按模块，均为 100% rename）

| 模块 | 文件数 | 落到 |
|---|---|---|
| alert | 35 | `api` / `service` / `repo` / `domain` / `kafka` |
| platform | 15 | `audit` / `event` / `kafka` / `security` / `trace` |
| security | 11 | `api` / `auth` / `config` |
| app | 3 | `config` |
| audit | 3 | `api` / `repo`（其余 10 个根包类见 S2 待办） |
| notify | 2 | `kafka` |
| ai | 1 | `mapper` |

## 备注（给后续任务）

1. 大批量移动源码目录后，Gradle build cache 会命中旧条目（本次 `platform` 产出空 jar，导致 `audit` 报 `程序包 com.triagedeck.platform.audit 不存在`）。处置：`./gradlew --stop && rm -rf ~/.gradle/caches/build-cache-1`（已执行），之后标准 `./gradlew clean build` 通过（`BUILD SUCCESSFUL in 1m 58s`，47 tasks）。今后若再整目录搬迁，先清缓存或加 `--no-build-cache`。
2. 目录对齐后仍未处理的层间倒置（留给 S2）：Controller 直连 Repository（`AlertActiveListController` / `AlertHistoryListController` / `AuditController`）、Repository 返回 `api` DTO、`AlertClearService` 依赖 `AlertClearController.AlertClearResponse`、`ApiError`/`AlertApiError`/`AiApiError` 三份同形、`audit` 根包 10 个类未分层。
3. 本次不覆盖任何 US，故 `docs/traceability.md` 不新增行。
