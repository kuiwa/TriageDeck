# T-REFACTOR-04 执行记录（S2-7：AuditController 收编进 service）

- 本任务给模型读了什么：`AGENTS.md`（§2.1.4 Controller 不写业务、§3 模块依赖、§5 事务只在 service）、`docs/02b-contract.md`（§3 #6 90 天跨度、#7 5 万行导出上限）、`AuditController` / `AuditRepository` / `CollectorState`、`AuditArchitectureTest`。
- 一次通过还是返工几次：一次通过（`./gradlew build` → BUILD SUCCESSFUL in 2m 30s，含 audit 5 条 ArchUnit、0 失败）。
- 人工改了哪里：无。

## 改动

| 文件 | 变化 |
|---|---|
| `audit/service/AuditQueryService.java`（新） | `list(...)` → `AuditEventPage(rows,total)`，`exportRows(...)` → `List<AuditEventRow>`；90 天跨度夹取、5 万行上限都在此层，超限抛 `ExportTooLargeException(limit)`；两个方法 `@Transactional(readOnly = true)` |
| `audit/api/AuditController.java` | 只保留 HTTP：时间解析 → 400、响应体/CSV 组装、BOM、文件名、`422 EXPORT_TOO_LARGE` 映射；**移除 `AuditRepository` 依赖**，同时删掉两个未使用的注入（`AuditWriter`、`SecurityContext`）与未用常量 |
| `audit/test/.../AuditArchitectureTest.java` | 删除 `only_service_uses_repository` 里的 `doNotHaveSimpleName("AuditController")` 例外——现在**没有任何例外** |

行为保持：CSV 列、BOM、文件名规则、错误码（400 `VALIDATION_FAILED` / 422 `EXPORT_TOO_LARGE`）、列表响应字段（含 collector 状态三字段）均未变。

## 验收

```text
./gradlew build                          → BUILD SUCCESSFUL in 2m 30s
audit ArchitectureTest                   → tests=5 failures=0（无例外）
grep 'audit.repo' audit/.../api/         → none（Controller 已零 repo 依赖）
宿主 jar（新代码）启动                    → /actuator/health = 200
GET /api/audit/events?from=…（无 token）  → 401（路由存在且受保护）
容器栈                                   → :8080 health = 200
```
