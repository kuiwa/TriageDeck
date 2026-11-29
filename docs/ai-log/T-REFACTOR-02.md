# T-REFACTOR-02 执行记录（S2：层间倒置修复，第一批）

- 本任务给模型读了什么：`AGENTS.md`（§2 硬约束、§3 模块依赖、§5 代码约定/复用判据）、`02b-contract.md`（§1.1 Severity、§3 #1 #2 #4、§4 错误码）、`lld/02-alert.md`（§3.2 §3.3）、现有 alert/audit 源码与 `AlertHistoryControllerTimeParseTest`、容器现场（`docker inspect`/psql 实库校验）。
- 一次通过还是返工几次：四个子项各一次通过；仅 S2-2a 因对已有文件做整段 `old_text` 替换失败（空白差异）改为脚本写入后一次通过。构建共 4 次 `./gradlew build`，全部 `exit=0`。
- 人工改了哪里：无。

## 子项与改动

| 子项 | 改动 | 文件 |
|---|---|---|
| S2-1 | 清除响应体提为 `api` 顶层 record；`AlertClearService.clear()` 改为 `void`，service 不再依赖 Controller | `api/AlertClearResponse.java`(新)、`api/AlertClearController.java`、`service/AlertClearService.java` |
| S2-2a | 活动列表 Controller 改走 `AlertReadPort` + `AlertFilter`；删除 Controller 内 `MapSqlParameterSource` 拼装与内部 `AlertPageView`；非法枚举/时间按契约返回 400 `VALIDATION_FAILED` | `api/IsoInput.java`(新)、`api/AlertActiveListController.java` |
| S2-2b | 历史列表 SQL 移入 `AlertHistoryRepository`（新增 `count`/`find`，删掉万能 `query(String,Map)`、`getCount`、未使用的 `findById`）；新增 `AlertHistoryService`；新增 domain 行模型与查询条件；View 由 domain 行映射 | `repo/AlertHistoryRepository.java`、`service/AlertHistoryService.java`(新)、`domain/AlertHistoryQuery|Row|Slice.java`(新)、`api/AlertHistoryView.java`、`api/AlertHistoryListController.java` |
| S2-5 | `audit` 根包 10 个类归位：`config`(AuditAopConfig) / `service`(AuditWriter, AuditWriterImpl, AuditableAuditAdvice, AccessDeniedAuditRecorder, KeycloakEventCollector, CollectorState) / `domain`(AuditCommand, AuditDetailSanitizer, IpMasker)；更新 `AuditController` import 与已有测试 import（**未改任何断言**） | 10 个文件 + `api/AuditController.java` + 测试 import |

## 验收

```text
./gradlew build                        → BUILD SUCCESSFUL（4 次，含 AlertHistoryControllerTimeParseTest）
目录/包名不一致文件                      → 0
audit 根包残留 .java                    → none
宿主 jar 启动（新代码，:18080）          → Started，/actuator/health = 200
  （Spring 装配验证：AlertActiveListController→AlertReadPort、AlertHistoryListController→AlertHistoryService
    均成功注入；日志出现 c.t.a.service.KeycloakEventCollector）
/api/alerts/active|history|.../clear    → 401（路由存在且受保护）
实库 SQL 形状（psql 等价语句）           → count 与分页查询均可执行
```

## 追加：S2-3（同一批次内完成，独立 commit `892fc0a`）

| 改动 | 内容 |
|---|---|
| 新增 domain 行模型 | `alert.domain.AlertRow` / `AlertSlice` / `AlertQuery` / `AlertEventRow`、`audit.domain.AuditEventRow` |
| Repository 只返回 domain | `AlertActiveRepository.findActive(AlertQuery, page, size)` → `AlertSlice`（删掉嵌套 `Page<T>`、未用的 `deleteById`、`MapSqlParameterSource` 入参）；`AlertEventRepository` → `List<AlertEventRow>`；`AuditRepository.findByCriteria` → `List<AuditEventRow>` |
| api 层负责映射 | `AlertView.from(AlertRow)`、`AlertEventView.from(AlertEventRow)`、`AuditEventView.from(AuditEventRow)`；`AlertView`/`AlertHistoryView` 的手写 Builder 删除 |
| 调用方调整 | `AlertReadPortImpl`：`AlertFilter` → `AlertQuery`，`AlertRow` → `AlertView`；`AlertDetailService`：事件行 → `AlertEventView`；`AuditController`：两处调用点补映射 |

验证：

```text
grep 'import ...api.' */repo/                     → none（repo 已零 api 依赖）
./gradlew build                                  → exit=0
目录/包名一致性                                   → mismatched: 0
宿主 jar（新代码）启动                             → Started in 52s，/actuator/health = 200
/api/alerts/active|history、/api/audit/events     → 401（路由正常、受保护）
实库 SQL（severity + last_seen_at 区间 + severity_rank 排序） → 可执行并返回数据
容器栈                                             → app 200 / 全 healthy
```

## 追加：S2-6（commit `b96a0e6`）

| 改动 | 内容 |
|---|---|
| 新增 domain 类型 | `alert.domain.AlertDetail`、`alert.domain.ClearedRecord`；`MergeFields` 由 `alert.api` 迁入 `alert.domain` |
| `AlertDetailService` | `findDetail()` 返回 `Optional<AlertDetail>`（事件为 `List<AlertEventRow>`、清除为 `ClearedRecord`）；`AlertDetailView.from(AlertDetail)` 在 api 层完成映射，删除 `AlertDetailView.Builder` |
| AI 响应组装 | `AiQueryService.query(String question, Integer limit)` 返回 `AiQueryService.AiQueryResult`（service 层 record），不再构造 `AiQueryResponse`；`AiQueryController.toResponse()` 组装 `AiFilter/AiQueryItem/AiQueryResponse` |
| AI 类型归位 | `Briefing` / `BriefingItem` 从 `ai.api` 迁入 `ai.domain`（它们只是模型 JSON 结构，不对外序列化）；`AiBriefingService` 从根包迁入 `ai.service` |

结果：`service` 层对 `api` 的依赖只剩 `alert.api.port` 契约类型（`AlertReadPort` + `AlertFilter/AlertView/AlertPageView`），符合 LLD-02 §2 的跨模块只读端口定义。

## 追加：S2-4（commit `a69f2be`）

| 改动 | 内容 |
|---|---|
| 统一错误类型 | 新增 `platform.error.ApiError(code,message,traceId)`；删除 `security.api.ApiError`、`alert.api.AlertApiError`、`ai.api.AiApiError` 三份同形 record |
| 引用方 | `security`(2)、`app`(1)、`alert`(5)、`ai`(2)、`audit`(1) 共 11 个文件改为引用 `platform.error.ApiError` |
| audit 错误响应 | `AuditController.validationError` / `writeJsonError` 改用 `ApiError`，不再手拼 `Map` |

## 本轮验收

```text
./gradlew build                                   → exit=0（S2-6、S2-4 各一次）
grep 'record .*ApiError'                          → 仅 1 处定义（platform.error.ApiError）
grep 'import ...api.' */service/                  → 仅 alert.api.port 契约类型
grep 'import ...api.' */repo/                     → none
目录/包名一致性                                    → mismatched: 0
宿主 jar 启动（新代码）                            → health=200
  GET /api/alerts/active（无 token）               → 401 {"code":"UNAUTHORIZED","message":"未认证或凭证已失效","traceId":"…"}
容器栈                                            → app/kafka/keycloak/postgres healthy，:8080 health=200
```

## 未完成

1. **S3**：各模块 ArchUnit 分层规则（S2 已清完层间倒置，现在上规则才不会红）。
2. **可选**：`ai` 根包仍有 `AiGateway` / `RelativeTimeResolver` / `QueryFilterMapper(ai.mapper)` 未按层归位；`alert.kafka` / `notify.kafka` 属适配层，需要在 ADR 里明确或收编。
3. **Docker 镜像重建**：本机 Docker VM 约 2GB，容器内 `gradle :app:bootJar` 长时间不完成（已中止）。需把 Docker Desktop 内存调到 ≥6GB 后 `docker compose build app && docker compose up -d app`，容器才会跑上新代码。


