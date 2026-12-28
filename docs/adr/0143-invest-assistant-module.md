# ADR-0143 投资助手独立模块（A 股行情、持仓与 LLM 迭代闭环）

- 状态：已实施
- 日期：2026-12-28
- 影响：`settings.gradle.kts`、`invest/`、`app/`、`security/`、`keycloak/`、`deploy/nginx/`、`frontend/invest/`、`docs/`
- 关联：ADR-0037（学习中心）、ADR-0140（零售平台）、AGENTS.md §3/§4/§10

## 背景

用户需要一个面向个人的 A 股投资助手：接入个股与宽基指数实时行情、维护持仓并计算盈亏、通过规则触发 LLM 生成投资建议与通知，并能回看历史行情、定位买入点、评估每次 LLM 决策是否正确。核心目标不是“给一次建议”，而是形成可复盘、可改进的闭环：收集决策执行结果 → LLM 诊断问题并给出提示词/规则调整提案 → 用户确认应用 → 继续评估，验证改动是否提升预测效果。

## 决策

1. **独立后端模块 `:invest`**（`com.triagedeck.invest`），只依赖 `platform` / `security`，由 `app` 装配；不修改 `alert`/`audit`/`ai`/`notify` 的业务逻辑与现有表。
2. **独立前端子域** `invest.kevivian.com`，第 5 个 Vite 入口 `frontend/invest/index.html`，复用 `shared` 的 OIDC 内存 token、`apiFetch`、TanStack Query 与手写 CSS 设计令牌（不引入未授权 UI/图表依赖，K 线用原生 SVG 手写）。
3. **行情适配器**：沿用天气 `Collector + Adapter` 思路，`QuoteCollector + QuoteProvider`（Eastmoney 主、Sina/Tencent 回退、Mock 测试），实时行情只进内存缓存；历史日 K 写入 `invest_quote_daily`，分时按需缓存 `invest_quote_minute`（默认保留 30 天）。
4. **用户准入**：共享 realm 保持 registrationAllowed（learn 自助注册依赖），invest 采用角色准入 `invest-user` / `invest-admin`；无角色不可访问。管理员通过应用内管理页（后端用最小权限服务账号调 Keycloak Admin REST）或 `scripts/invest-users.sh` 创建/停用/重置用户；不开放自助注册。
5. **持仓账本**：`invest_trade` 只增（买入/卖出/调整/撤销补偿），`invest_position` 同事务 upsert；移动加权平均成本计算浮盈亏/当日盈亏/已实现盈亏；行内快捷调整数量、一键加仓/移除、撤销流水。
6. **LLM 只读**：通过 `platform.ModelGateway` 调用现有模型配置；建议输出严格 JSON 并校验；失败降级规则文本；不写持仓、不下单，固定免责声明。
7. **决策评估与迭代闭环**：`invest_advice` 记录触发价格/行情快照/规则快照/提示词版本/模型；`AdviceEvaluationJob` 按 T+1/3/5/20 计算收益与正确性并写 `invest_advice_eval`；`IterationReviewService` 汇总评估与人工反馈，让 LLM 产出诊断和逐条提案（`invest_iteration` / `invest_iteration_proposal`），用户逐条接受/拒绝/修改后应用（生成新提示词版本或更新规则快照），支持回滚与前后指标对比、LLM 复盘评论。
8. **通知**：站内通知 + SSE、浏览器 Web Notification、Webhook（钉钉/企业微信/Server酱）；Webhook 地址/密钥 AES-GCM 加密存储，接口脱敏，失败有限重试。
9. **不新增依赖**：HTTP 用 Spring `RestTemplate`/JDK `HttpClient`，加密用 JDK `javax.crypto`，SSE 用 `SseEmitter`，调度用 `@Scheduled`。

## 契约/代码改动清单

- 数据库：`app/src/main/resources/db/migration/V30__invest.sql`（14 张 `invest_*` 表，仅新增不改旧表）；`V31__audit_invest_actions.sql` 扩展管理员操作审计约束。
- 后端：`settings.gradle.kts` 增加 `:invest`；`app/build.gradle.kts`、`Dockerfile` 增加模块；`invest/` 新增模块；`security` 增加角色映射、Casbin 字典与策略、`/invest/**` 静态入口、`investUrl` runtime-config；`app` SPA forward `/invest/callback`。
- 前端：`frontend/invest/index.html`、`frontend/src/invest/**`、`vite.config.ts`、`package.json`。
- 部署：`deploy/nginx/triagedeck-invest.conf`、`keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json`、`docker-compose.yml`（`invest-user`/`invest-admin` 角色、provisioner 客户端、回调 URI）、`app/src/main/resources/application.yaml`、`scripts/invest-users.sh`。
- 文档：`docs/invest/requirements-v1.md`、`docs/invest/contract-v1.md`、`docs/lld/07-invest.md`、`docs/plan/invest-assistant-v1.md`、`docs/api/openapi.yaml`、`docs/ai-log/invest-v1.md`。

## 测试计划

- 单元：代码规范化与标的解析、行情响应解析（Eastmoney/Sina/Tencent）、移动加权成本与买卖/调整/撤销盈亏、规则评估与冷却、建议 JSON 校验与降级、迭代提案校验与护栏、评估收益/正确性判定、Webhook 加密脱敏。
- 集成（Testcontainers/ArchUnit）：`:invest` 不依赖其他业务模块、Controller 无事务/无 repo 依赖、多用户 `owner_id` 隔离、流水→持仓事务一致、历史行情幂等 upsert、迭代应用/回滚。
- 前端：`npm run build`（typecheck + 打包）。
- CI 门禁：`python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`。

## 替代方案

- 把投资助手塞进 `alert` 或 `ai` 模块：会污染告警领域、增加跨模块依赖，且投资数据模型与告警无共享不变量，不采用。
- 引入第三方行情 SDK / 图表库：违反 AGENTS §4 依赖白名单，且免费源可随时替换，不采用。
- 开放自助注册：当前需求要求管理员创建账号，且投资数据敏感，不采用；未来只调整准入策略，不改变业务表结构。

## 后果

- 正面：投资助手与现有业务隔离、可独立演进；行情可换源；LLM 决策可量化评估并持续迭代；用户数据按账号隔离。
- 负面：免费公开行情接口非官方，存在限流/延迟/字段变更风险；14 张新表与 5 个前端入口增加维护面；LLM 迭代需人工把关，避免过拟合与小样本噪声。

## 提交记录

- commit-id：ddfffd4（投资助手一期；部署验证通过）
- 提交信息：`feat(invest): 投资助手模块、持仓、行情历史与 LLM 迭代闭环 [ai-generated]`
