# T-REFACTOR-03 执行记录（S3：ArchUnit 分层规则）

- 本任务给模型读了什么：`AGENTS.md`（§3 模块依赖与「每模块一条 ArchUnit」要求、§4 依赖清单）、`gradle/libs.versions.toml`（`archunit-junit5` 1.2.2）、各模块 `build.gradle.kts`、全仓 `import com.triagedeck.<module>` 实测依赖统计。
- 一次通过还是返工几次：代码一次写完；构建返工 1 次——`app` 模块没有 `useJUnitPlatform()`，JUnit 5 的 `@ArchTest` 未被发现（`failOnNoDiscoveredTests`），补上测试配置后全绿。
- 人工改了哪里：无。

## 新增规则（7 个模块 / 19 条）

| 模块 | 规则 |
|---|---|
| `alert` (5) | domain 不依赖其它层；repo 不依赖 api；api 不依赖 repo；service 不依赖 api（唯一例外 `AlertReadPortImpl`）；不依赖 audit/ai/notify |
| `audit` (5) | domain 不依赖其它层；repo 不依赖 api；service 不依赖 api；**只有 service 可用 repo**（已知例外 `AuditController`，注释标明待收编）；不依赖 alert/ai/notify |
| `ai` (3) | 只允许 `alert.api`（含 port），不得碰 alert repo/service/kafka 与 audit/notify/security；service 不依赖 ai.api；ai.domain 不依赖上层 |
| `platform` (1) | 共享内核不依赖任何业务模块 |
| `security` (2) | 不依赖业务模块；`auth` 不被反向依赖（api/config 才可依赖 auth） |
| `notify` (1) | 只依赖 platform |
| `app` (2) | 没有模块反向依赖 app；app 不碰任何 `..repo..` |

同时给 `platform/security/audit/ai/notify/app` 补 `testImplementation(libs.archunit)`（版本已固定，非新增依赖），并给 `app` 补 `useJUnitPlatform()`。

## 验收

```text
./gradlew build                       → BUILD SUCCESSFUL in 1m 36s
各模块 ArchitectureTest 执行数           → ai 3 / alert 5 / app 2 / audit 5 / notify 1 / platform 1 / security 2（共 19）
失败数                                  → 0
变异测试（临时在 alert.api 引入 AlertActiveRepository）
  → AlertArchitectureTest > api_does_not_depend_on_repository FAILED（证明规则会真实失败）
删除探针后重跑                          → BUILD SUCCESSFUL
工作区                                  → clean
```

## 备注

1. `AuditController` 直连 `audit.repo.AuditRepository` 是当前唯一“已知例外”，已写进 `AuditArchitectureTest` 注释；把它收进 service 后可删掉该例外（建议记为 S2-7）。
2. 大批量新建/移动源码后若 Gradle 缓存异常，仍按 `T-REFACTOR-02` 备注清理 `~/.gradle/caches/build-cache-1`。
