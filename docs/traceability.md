# 需求追溯矩阵（traceability）

> 每条 US 一行；`状态` 列只有 `本期 / 二期`，**不允许空列**。
> 测试列写「计划」表示已进入 LLD 测试表但尚未实现（T13 交付时全部改为实际测试类名）。
> 端点编号对应 `02b-contract.md §3`（#1…#12）。

| US | 一句话 | 状态 | 设计章节 | LLD 小节 | 端点 | 表 | 测试 / T |
|---|---|---|---|---|---|---|---|
| A1 | 统一登录 | 本期 | §7.1 | `lld/01 §4.1 §5 §8` | #11 | — | `WhoamiIT` / T02 |
| A2 | 登出 | 本期 | §7.2 | `lld/01 §7 §8` | —（Keycloak） | — | e2e 登出 + 审计 LOGOUT / T02 T09 T13 |
| A3 | 角色差异 | 本期 | §4.3 §4.4 | `lld/01 §2 §5` | #11 #12 | — | `WhoamiIT` `PermissionCheckIT` / T03 |
| A4 | 后端拦截越权 | 本期 | §4 §6.1 | `lld/01 §4.2 §7` | #4 #12 | `audit_event` | `AccessDeniedAuditIT` / T03 T08 |
| A5 | 授权可配置 | 本期 | §4.1 §4.4 | `lld/01 §3 §4.3` | #12 | — | `PermissionServiceTest` `PermissionCheckIT` / T03 |
| B1 | 双入口上报 | 本期 | §2.5 §5.1 | `lld/02 §4.1`、`lld/05 §4.1` | #5 | `alerts_active` `alert_event` | `AlertKafkaConsumerServiceTest` `NotificationConsumerServiceTest` `DomainEventBusTest` / T04 T10 |
| B2 | 去重聚合 | 本期 | §2.5 | `lld/02 §3.1 §4.1 §4.2` | #5 #3 | `alerts_active` `alert_event` | `AlertIngestIT` `FingerprintTest` / T04 |
| B3 | 活动列表 | 本期 | §3(#1) §2.1 | `lld/02 §3.3 §5` | #1 | `alerts_active` | `ActiveListIT` / T05 |
| B4 | 告警详情 | 本期 | §3(#3) §2.4 | `lld/02 §3.3 §5` | #3 | `alert_event` | `AlertDetailIT` / T05 |
| B5 | 清除移入历史 | 本期 | §2.6 §3(#4) | `lld/02 §3.2 §4.3` | #4 | `alerts_active` `alerts_history` | `ClearIT` / T06 |
| B6 | 历史查询 | 本期 | §3(#2) §2.2 | `lld/02 §3.3 §5` | #2 | `alerts_history` | `HistoryIT` / T07 |
| | B7 | 自动清除（可选） | 本期（天气日报次日过期受限例外） | §2.6（`clear_mode`）、ADR-0018 | `lld/02 §1` | — | `alerts_history.clear_mode` | `WeatherAlertExpiryServiceTest` / ADR-0018 |
| B8 | 级别分布看板 | 本期 | §3(#1) §2.1 | `lld/02 §3.3` | #1 | `alerts_active` | `SeverityDashboard`（前端，复用 #1） / 增量 |
| C1 | 登录登出记录 | 本期 | §6.4 §7.3 | `lld/03 §4.3 §5` | #6 | `audit_event` `keycloak_cursor` | `KeycloakCollectIT` / T09 |
| C2 | 清除留痕 | 本期 | §6.1 §6.2 §6.3 | `lld/03 §4.1 §7` | #4 #6 | `audit_event` | `AuditWriteIT` / T06 T08 |
| C3 | 越权留痕 | 本期 | §6.1 | `lld/03 §4.2`、`lld/01 §4.2` | #4 #6 | `audit_event` | `AccessDeniedAuditIT` / T08 |
| C4 | 统一时间线 + 导出 | 本期 | §6.1 §3(#6 #7) | `lld/03 §3.2 §3.3 §5` | #6 #7 | `audit_event` | `AuditQueryIT` `AuditExportIT` `AuditControllerTest` / T08 T09 T13(audit) |
| C5 | 脱敏 | 本期 | §6（I-C2） | `lld/03 §7`、契约 §6.1 §6.2 | #6 #7 | `audit_event` | `AuditDetailSanitizerTest` `IpMaskerTest` `AuditMaskingServiceTest` / T08 T13(audit) |
| C6 | 完整性校验（可选） | 二期 | — | — | — | `audit_event`（预留 `prev_hash/hash`） | 二期（ADR-0009） |
| D1 | 告警简报 | 本期 | §8 §3(#8) | `lld/04 §4.1 §9` | #8 | `alert_event`（证据） | `BriefingIT` / T11 |
| D2 | 自然语言查询 | 本期 | §8 §3(#9) | `lld/04 §4.3 §9` | #9 | 经 `AlertReadPort` | `AiQueryIT` / T12 |
| D3 | 交接摘要（可选） | 二期 | §3(#10) 契约位 | — | #10（未实现） | `audit_event` | 二期（ADR-0009） |
| D4 | AI 只建议不动手 | 本期 | §8 | `lld/04 §1 §6 §7`、`lld/05`（无写路径） | #8 #9 | — | `PromptBuilderTest` `AiArchTest` `BriefingIT` / T11 T12 |

## 统计

- 本期 20 条 / 二期 3 条（B7、C6、D3）——与 `03-scope-v1.md §1` 一致。
- 非功能：NFR-01…08 的落点见 `02-design.md §9.1`，度量命令见各 LLD §9。

## 交付检查（T13）

1. 上表无空单元格（`状态` 必须有值；二期行在 `LLD 小节` 写 `—` 是允许的）。
2. 每条 `测试` 列改为**真实存在的测试类名**，并在 `docs/ai-log/Txx.md` 记录实测结论。
3. 端点列必须能在 `02b-contract.md §3` 找到同编号小节。

## 学习中心（任务 #34–#36、#40–#42、#51–#55、#57–#78，ADR-0037 / ADR-0038 / ADR-0039 / ADR-0041 / ADR-0042 / ADR-0049 / ADR-0050 / ADR-0051 / ADR-0052 / ADR-0053）

| 需求 | 实现位置 | 端点 | 表 | 测试 |
|---|---|---|---|---|
| 官网入口跳转 learn 子域 | `frontend/src/landing/LandingApp.tsx`、`deploy/nginx/triagedeck-learn.conf` | — | — | `npm run build`；手工 `curl -I https://learn.<域名>/` |
| 注册/登录 | Keycloak 自助注册 + 角色 `learner`；学习中心登录门提供「登录 / 注册新账号」（`prompt=create`） | `/runtime-config.js`、OIDC | `learn_profile` | `npm run typecheck && npm run build`；手工点注册进 Keycloak 注册表单 |
| 当前用户与退出 | `LearnApp` 顶栏（档案昵称优先，回落 Keycloak 用户名）+ `signoutLearn()` | — | `learn_profile` | 手工登录/退出 |
| 孩子 / 年级 / 教材 | `LearnProfileService`、`LearnChildRepository` | #26–#31 | `learn_child`、`learn_child_grade` | 手工 + 服务测试 |
| 教材上传与 RAG | `LearnTextbookService`、`LearnRetrievalService` | #32–#35 | `learn_textbook*`、`learn_knowledge_point` | 手工导入示例教材并检查召回 |
| 教材管理（admin） | `LearnTextbookJobService`、`LearnTextbookParseService`、`TextbookStructureNormalizer`、`EnglishTextbookNormalizer`、`Docx/PdfTextbookParser`、`LearnBodyLimitFilter`、`TextbookPanel`（ADR-0046 / ADR-0047） | #53–#58 | `learn_textbook*`、`learn_textbook_job` | `DocxTextbookParserTest` `PdfTextbookParserTest` `TextbookTreeBuilderTest` `TextbookStructureNormalizerTest` `EnglishTextbookNormalizerTest` `MarkdownReferenceExtractorTest` `LearnTextbookServiceTest` `LearnTextbookJobServiceTest` `LearnBodyLimitFilterTest` |
| 扫描版 PDF OCR | `LearnTextbookParseService`、`VisionOcrClient`、`PdfPageImageRenderer`、`PdfTextbookParser#scan`（ADR-0042） | #55–#58 | `learn_textbook_job` | `VisionOcrClientTest` `LearnTextbookParseServiceTest` `PdfTextbookParserTest` `LearnTextbookJobServiceTest` |
| 上传任务与进度 | `LearnTaskService`、`LearnUnitCatalog`、`LearnUploadStore`（ADR-0050：单元绑定） | #36–#43 | `learn_upload_task`、`learn_task_image` | `LearnUnitCatalogTest`；手工上传 + 轮询 |
| 错题识别与标注 | `LearnAnalysisService`、`ModelAnnotationParser`、`LearnImagePreprocessor`、`RedInkDetector`、`DeepSeekOcrClient`、`AnnotationMerger`、`AnnotationCanvas`（ADR-0049 / ADR-0050 / ADR-0051 / ADR-0052 / ADR-0053） | #43–#46 | `learn_annotation` | `ModelAnnotationParserTest` `LearnImagePreprocessorTest` `RedInkDetectorTest` `OcrMarkupParserTest` `AnnotationMergerTest` `DeepSeekOcrClientTest` `LearnSqlIT` |
| 单任务总结（知识点+题型） | `LearnSummaryService` | #47–#48 | `learn_summary` | `LearnSummaryServiceTest` |
| 历史记录 | `LearnTaskService#list` | #37–#38 | `learn_upload_task` | `LearnSqlIT`（不传/传 childId 两条路径） |
| 阶段汇总（薄弱单元/题型） | `LearnStageReportService` | #49–#51 | `learn_stage_report*` | `LearnStageReportServiceTest` `LearnSqlIT` |
| 识别管线（红迹+OCR+可选逐块判定）与题目状态/筛选 | `LearnAnalysisService`、`QuestionBlockGrouper`、`LearnImageCropper`、`AnnotationCanvas`（ADR-0052） | 新增 `#62–#73` | `learn_annotation.status` | `QuestionBlockGrouperTest` `LearnImageCropperTest` |
| 模型选择 | `ModelGateway`、`ModelOption`、`AiProperties`、`AiGateway`、`LearnModelController`、学习中心顶栏下拉（ADR-0050） | 新增 `#59` | — | `AiGatewayTest`；手工切换模型 |
| OCR 管线诊断、单图识别、红迹开关与统计修复 | `LearnAnalysisService`、`OcrMarkupParser`、`QuestionBlockGrouper`、`LearnTaskService`、`LearnTaskController`、`AnnotationCanvas`、`LearnApp`（ADR-0054） | 新增 `#62–#63`；增强 `#38/#43` | `learn_task_image`（V11 诊断列） | `OcrMarkupParserTest` `QuestionBlockGrouperTest` `LearnTaskStatsTest` `DeepSeekOcrClientTest` `LearnSqlIT` |
| OCR purpose 改 rich_layout_recognition 与解析器修复 | `OcrMarkupParser`、`DeepSeekOcrClient`、`LearnProperties`、`application.yaml`（ADR-0055） | 增强 `#43` | — | `OcrMarkupParserTest` `DeepSeekOcrClientTest` |
| 任务改名/复制、一次性识别与总结、追加图片、颜色、TP/FN/FP 统计、界面精简与图片预览缓存 | `LearnTaskService`、`LearnTaskRepository`、`LearnAnalysisService`、`LearnSummaryService`、`LearnRetrievalService`、`LearnUploadStore`、`LearnTaskController`、`AnnotationCanvas`、`LearnApp`（ADR-0056） | 新增 `#64–#65`；增强 `#38/#40/#41/#43/#47/#62` | `learn_upload_task.analysis_count`、`learn_task_image.analyzed_at`、`learn_annotation.auto_status`（V12） | `LearnTaskStatsTest` `LearnRetrievalServiceTest` `LearnSqlIT`；前端 typecheck/build |
| AI 标注删除转 DELETED（灰色/FP/只看删除）、任务学科信息与编辑 | `LearnTaskService`、`LearnTaskRepository`、`LearnTaskController`、`AnnotationCanvas`、`LearnApp`（ADR-0057） | 增强 `#38/#46/#64` | `learn_annotation.status` 增加 `DELETED`（V13） | `LearnTaskStatsTest`；前端 typecheck/build |
| 错题自动关联关键词召回、重新关联接口、总结错题编号、详情布局与阶段汇总标签页 | `LearnTextbookRepository`、`LearnRetrievalService`、`LearnTaskService`、`LearnSummaryService`、`LearnApp`、`AnnotationCanvas`（ADR-0058） | 新增 `#66`；增强 `#47/#64` | — | `LearnRetrievalServiceTest` `LearnSummaryServiceTest`；前端 typecheck/build |
| 任务编辑同步、阶段汇总仅选作业/保存展示、任务废弃标记与可打印错题集 | `LearnTaskService`、`LearnStageReportService`、`LearnSummaryRepository`、`LearnApp`、`AnnotationCanvas`（ADR-0061） | 新增 `#67`；增强 `#37/#38/#49/#50/#51` | `learn_upload_task.deprecated`（V14） | `LearnStageReportServiceTest` `LearnSqlIT`；前端 typecheck/build |
| 学习中心错题集完整题目、历史列表错题数/学科标签、废弃后彻底删除、卡片抽屉美化、学期年级、错题框预览 | `LearnAnalysisService`、`OcrMarkupParser`、`QuestionBlockGrouper`、`LearnTaskService`、`LearnProfileService`、`LearnChildRepository`、`LearnTextbookRepository`、`LearnApp`、`AnnotationCanvas`（ADR-0062~0068） | 新增 `#106–#112`；增强 `#37/#38/#39/#44/#49/#50` | `learn_annotation.question_text`（V15）、`learn_child_grade` 生效索引（V16） | `OcrMarkupParserTest` `QuestionBlockGrouperTest` `LearnTaskServiceTest` `LearnSqlIT`；前端 typecheck/build |
| 教材档案联动、实体 ID、导出回传、知识库仅 admin、删除孩子提示、模型/红迹移除、一次性识别与总结、全题集/错题集打印、标注交互、孩子档案卡片、统计开关 | `LearnProfileService`、`LearnTextbookService`/`Repository`/`Controller`、`ContentListTextbookParser`、`LearnAnalysisService`、`LearnTaskService`、`LearnSummaryService`、`OcrMarkupParser`、`QuestionBlockGrouper`、`LearnApp`、`AnnotationCanvas`（ADR-0069~0071） | 新增 `#31b/#35b/#35c`；增强 `#24/#26/#28/#32/#33/#35/#43/#47/#53/#62/#63` | — | `LearnTextbookServiceTest` `LearnSqlIT` `ContentListTextbookParserTest` `QuestionBlockGrouperTest` `LearnTaskServiceTest`；前端 typecheck/build |
| 详情统计恢复、删除转正确、题集题号/数量/上移、标注点击编辑与更多操作、题目版本/合并/排序、跨页拼接、打印预览修复 | `LearnTaskService`/`Repository`、`LearnAnnotationController`、`CrossPageQuestionMerger`、`LearnApp`、`AnnotationCanvas`（ADR-0073~0074） | 新增 `#68/#69/#70`；增强 `#38/#46/#48/#62` | `learn_annotation.edited_question_text/active_version/merged_into/sort_order`（V17） | `CrossPageQuestionMergerTest` `QuestionBlockGrouperTest` `LearnTaskStatsTest` `LearnSqlIT`；前端 typecheck/build |

## 零售平台（个人学习，ADR-0140）

> 零售模块的 US-R、端点 R-1…R-22 与表结构见 `docs/retail/requirements-v1.md`、`docs/retail/contract-v1.md`。

| US | 一句话 | 状态 | 设计章节 | LLD 小节 | 端点 | 表 | 测试 / 提交 |
|---|---|---|---|---|---|---|---|
| US-R1 | 主数据维护 | 本期 | `plan/retail §1.2` | `lld/06 §1 §5` | R-2~R-4 | `retail_dealer` `retail_inventory_node` `retail_channel_shop` `retail_user_scope` | `MasterDataServiceTest` `RetailMasterControllerTest` `RetailMigrationIT` / 54d9a22 |
| US-R2 | 商品同步与 SKU 映射 | 本期 | `plan/retail §1.2` | `lld/06 §3 §5` | R-5 R-18 R-22 | `retail_product` `retail_sku_mapping` `retail_local_erp_product` | `ProductSyncServiceTest` / 54d9a22 |
| US-R3 | 库存账本与不变量 | 本期 | `plan/retail §3.2` | `lld/06 §3 §4` | R-10~R-13 | `retail_inventory_balance` `retail_inventory_ledger` `retail_stock_reservation` | `InventoryServiceTest` `RetailMigrationIT` / 4346609 |
| US-R4 | 订单幂等接入 | 本期 | `plan/retail §3.2` | `lld/06 §4.1 §6` | R-6 R-19 | `retail_order` `retail_order_line` | `OrderServiceTest` `RetailMigrationIT` / 4346609 |
| US-R5 | 审核/取消与状态机 | 本期 | `plan/retail §3.3` | `lld/06 §4.1 §4.3` | R-7~R-9 | `retail_order` `retail_stock_reservation` | `OrderServiceTest` / 4346609 |
| US-R6 | 出库履约 | 本期 | `plan/retail §1.2` | `lld/06 §4.2` | R-14 R-15 | `retail_outbound` `retail_outbound_line` | `FulfillmentServiceTest` / 4346609 |
| US-R7 | 配送安装 | 本期 | `plan/retail §1.2` | `lld/06 §4.2` | R-16 | `retail_delivery_install` | `FulfillmentServiceTest` / 4346609 |
| US-R8 | 经销商数据隔离 | 本期 | `plan/retail §3.4` | `lld/06 §4.5` | R-1 R-10 R-11 | `retail_user_scope` | `RetailScopeServiceTest` `RetailScopeGuardTest` `RetailMeControllerTest` / 4346609 |
| US-R9 | ERP outbox/inbox 与重试 | 本期 | `plan/retail §3.2 I-R10` | `lld/06 §4.4` | R-21 | `retail_erp_outbox` `retail_local_erp_receipt` `retail_integration_inbox` | `OutboxServiceTest` `RetailMigrationIT` / 4346609 |
| US-R10 | 模拟入口与演示数据 | 本期 | `plan/retail §2.6` | `lld/06 §8` | R-19 R-20 | — | `OrderServiceTest` `scripts/seed-retail-demo.sh` / 4346609 |
| US-R11 | 总部看板 | 本期 | `plan/retail §1.2` | `lld/06 §3 §5` | R-17 | 聚合查询 | `DashboardServiceTest` / 4346609 |
| US-R12 | 独立子域 | 本期 | `plan/retail §6` | `lld/06 §1 §8` | `/api/retail/**` | — | `SpaWebConfigTest` `RuntimeConfigControllerTest`、nginx 验收 / ea8f2bd |
| US-R13 | 领域隔离 | 本期 | `plan/retail §5.1` | `lld/06 §7` | — | — | `PermissionServiceTest` `JwtRoleConverterTest` / ea8f2bd |

## 投资助手（ADR-0143）

> 需求与契约见 `docs/invest/requirements-v1.md`、`docs/invest/contract-v1.md`、`docs/lld/07-invest.md`。

| US | 一句话 | 状态 | 设计章节 | 端点 | 表 | 测试 / 提交 |
|---|---|---|---|---|---|---|
| US-I1~I4 | 角色准入、管理员创建用户、按 owner 隔离 | 本期 | `lld/07 §7` | `/me`、`/admin/users` | `audit_event`（V31） | `InvestArchitectureTest` `RuntimeConfigInvestUrlTest` `scripts/invest-users.sh` |
| US-I5~I8 | 行情适配器、实时缓存、历史日 K/分时与 K 线标记 | 本期 | `lld/07 §3` | `/instruments/search` `/quotes` `/history` | `invest_quote_daily` `invest_quote_minute` | `SymbolsTest` `InvestMigrationIT` `KLineChart` |
| US-I9~I12 | 自选、流水、持仓盈亏、便捷调整/撤销/移除 | 本期 | `lld/07 §4` | `/watchlist` `/portfolio` `/trades` `/positions/*` | `invest_watchlist` `invest_trade` `invest_position` | `PortfolioCalculatorTest` `InvestMigrationIT` |
| US-I13~I17 | 规则、AI 设置、提示词版本、通知与 Webhook | 本期 | `lld/07 §5 §6` | `/rules` `/ai-setting` `/prompt-versions` `/notifications` `/notify-channels` | `invest_alert_rule` `invest_ai_setting` `invest_prompt_version` `invest_notification` `invest_notify_channel` | `RuleEvaluatorTest` `AdviceParserTest` `NotificationCryptoTest` |
| US-I18~I20 | 决策评估、统计与 LLM 迭代复盘闭环 | 本期 | `lld/07 §5` | `/advice/*` `/analytics/*` `/iterations/*` | `invest_advice` `invest_advice_eval` `invest_iteration` `invest_iteration_proposal` | `AdviceParserTest` `InvestMigrationIT` |
