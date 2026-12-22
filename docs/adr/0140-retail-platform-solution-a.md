# ADR-0140 家具全渠道零售平台一期（方案 A：现有单体新增 `:retail` 模块）

- 状态：已实施（R0 文档 + R1 骨架/权限/子域入口）
- 日期：2026-12-23
- 影响：新增 `:retail` 模块、Flyway V26–V28、Casbin 策略与 Keycloak 角色增量、`retail.kevivian.com` 子域、前端第四入口
- 依赖：ADR-0017（动态配置）、ADR-0020（默认配置在仓库/覆盖在服务器）、ADR-0037（独立子域入口）、ADR-0072（双 CI/CD）

## 背景

依据 `.local/MinerU_markdown_家具全渠道销售及库存协同平台功能方案_2135242535054979072.md`，需要建设家具全渠道销售及库存协同平台：接入京东/天猫/抖音等网店订单，管理工厂仓与经销商店面库存，按规则分仓发货，回传 ERP，并提供总部看板与经销商独立账号。

当前仓库是单进程 Spring Boot 模块化单体（`platform/security/alert/audit/ai/notify/site/learn/app`），没有真实平台开放接口、没有 ERP 接口文档与沙箱。

**定位**：`retail` 是个人学习模块，用于深入实践 ERP 核心业务，不对其他用户开放，不承载生产业务。因此不要求高可用、压测、容量规划；服务器维持现有 4C/4G。

## 决策

1. **方案 A：新增 Gradle 模块 `:retail`**，包根 `com.triagedeck.retail`，只依赖 `platform` 与 `security`，不依赖其他业务模块。
2. **一期做垂直闭环**：模拟渠道订单接入 → SKU 映射 → 可用库存判断 → 锁库 → 工厂仓出库（拣货/复核/发货）→ 配送/安装/签收 → 模拟 ERP 幂等回传 → 总部基础看板；经销商独立账号管理本店库存与流水。
3. **无外部接口用内置模拟适配器**：
   - 端口 `ChannelOrderPort`、`ErpGatewayPort` 保持不变，一期实现 `SimulationChannelAdapter`、`LocalErpAdapter`；
   - 新增本地 ERP 镜像表 `retail_local_erp_product`、`retail_local_erp_receipt`，仅适配器访问；
   - 页面内置“模拟下单”“ERP 商品同步”“注入 ERP 投递失败”“ERP 回传记录”，全部经与真实入口相同的业务管道；
   - 配置开关 `app.retail.simulation.enabled`，关闭后 `/api/retail/sim/**` 返回 404。
4. **单 Keycloak realm**：沿用 `triagedeck` realm 与客户端 `triagedeck-spa`，仅新增 `retail-operator` / `retail-warehouse` / `retail-dealer` 角色与 redirect URI；领域隔离由 Casbin 默认拒绝实现。
5. **领域隔离**：`learner` 只能访问 `learn`，零售角色只能访问 `retail`；跨领域访问须单独申请，以 ADR + `policy.csv` 增量落地。
6. **独立子域**：生产入口 `https://retail.kevivian.com`，复用 `triagedeck-spa`，token 仅内存；nginx 仅放行零售路径与 `/api/retail/`。
7. **数据范围**：动作权限走 Casbin，数据范围走 `retail_user_scope` 与 `RetailDataScope`（`ALL` / `DEALER_SCOPED` / `NODE_SCOPED`），服务层强制过滤。
8. **不新增依赖、不引入状态机库/调度中间件/图表库**；状态机手写枚举 + 合法迁移表，outbox 用 `@Scheduled`。
9. **数据不变量**：可用量 = 现有量 − 锁定量 且非负；每次库存变化写只增流水；条件更新或单语句实现并发控制，禁止先查后改与应用锁。

详细技术栈与复用地图见 `docs/plan/retail-platform-v1.md §2.4–§2.6`。

## 契约 / 代码改动清单

- `docs/adr/0140-retail-platform-solution-a.md`：本 ADR
- `docs/retail/requirements-v1.md`：一期需求与 US-R 验收条目
- `docs/retail/contract-v1.md`：字段级契约（枚举、错误码、表逐列、接口、权限、脱敏）
- `docs/lld/06-retail.md`：零售 LLD（9 节）
- `docs/plan/retail-platform-v1.md`：实施计划与进度
- `app/src/main/resources/db/migration/V26__retail_master.sql`、`V27__retail_order_inventory.sql`、`V28__retail_fulfillment_integration.sql`（DDL 确认后）
- `settings.gradle.kts`、`retail/build.gradle.kts`、`app/build.gradle.kts`、`Dockerfile`
- `security/src/main/resources/casbin/policy.csv`、`security/src/main/java/com/triagedeck/security/auth/JwtRoleConverter.java`（受管角色白名单）
- `keycloak/realm-export.json`、`keycloak/triagedeck-spa-client.patch.json`、`scripts/sync-keycloak-client.sh`
- `deploy/nginx/triagedeck-retail.conf`、`scripts/install-reverse-proxy.sh`
- `compose.server.yml`、`app/.../SpaWebConfig.java`、`security/.../RuntimeConfigController.java`
- `frontend/vite.config.ts`、`frontend/package.json`、`frontend/retail/index.html`、`frontend/src/retail/*`
- `docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- `scripts/seed-retail-demo.sh`、`scripts/send-retail-orders.sh`

## 测试计划

- 单测：状态机合法/非法迁移、库存不变量、数据范围解析、领域隔离（`learner` 不得访问 `retail`，零售角色不得访问其他领域）。
- Testcontainers 集成测试：并发锁库不超卖、账本与余额一致、重复下单/重复 Kafka 幂等、outbox 重试与 `DEAD`、经销商数据隔离、未映射 SKU 拒绝、取消释放锁库。
- ArchUnit：`retail` 不依赖其他业务模块内部包；Controller 不注入 Repository。
- 前端：`npm run typecheck && npm run build`，无 `any` / `@ts-ignore` / localStorage token。
- 部署前：本地执行 `local-pipeline-test`；子域验收按计划 §6.5。

## 替代方案

- 方案 B（独立服务/仓库）：与当前模块化单体约束冲突，运维与 CI 成本高，不采用。
- 独立 Keycloak realm：账号与运维成本高、收益不足，不采用；仅未来需要独立租户/身份源时再评估。
- 引入状态机库/消息中间件/审批流引擎：属于过度设计，不采用。

## 后果

- 正面：零售业务可独立演进，边界清晰；无外部接口也能通过模拟入口、种子数据与自动化测试完成真实使用与验收；不新增容器与依赖。
- 负面：本地 ERP 镜像是模拟实现，真实平台/ERP 对接留到二期；经销商多门店、自动分仓优化、售后完整流程等二期再做。

## 提交记录

- commit-id：（待回填）
- 提交信息：`docs(retail): R0 零售平台需求、契约与 LLD [ai-generated]`
