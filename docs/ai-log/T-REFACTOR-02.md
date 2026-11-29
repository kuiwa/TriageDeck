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

## 未完成（需下一轮或批准）

1. **S2-3 余下**：`AlertActiveRepository`、`AlertEventRepository`、`AuditRepository` 仍返回 `api` DTO（History 已改为 domain 行）。
2. **S2-4**：`ApiError` / `AlertApiError` / `AiApiError` 三份合一到 `platform`（跨模块，需明确批准）。
3. **S3**：ArchUnit 分层规则（须在 S2-3 完成后再上，否则规则会红）。
4. Docker 镜像重建受本机 Docker VM 内存（约 2GB）限制：`gradle :app:bootJar` 在容器内极慢（>7min 未完成，已中止）；需把 Docker Desktop 内存调到 ≥6GB 后再 `docker compose build app`。
