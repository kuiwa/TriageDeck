# LLD-06 零售平台（retail）

> 状态：v1.0 待评审（R0，2026-12-23）
> 覆盖 US-R1…US-R13，承接 `docs/plan/retail-platform-v1.md` R1–R8。
> 字段、枚举、错误码、表结构见 `docs/retail/contract-v1.md`；本册写行为、时序与边界。

## 1. 范围与边界

**负责**：

- 主数据、商品映射、库存账本与锁库、订单接入/审核/取消、出库与配送安装、ERP outbox/inbox、模拟入口、总部看板。
- 数据范围 `RetailDataScope`：`ALL` / `DEALER_SCOPED` / `NODE_SCOPED`，服务层强制过滤。
- 独立子域 `retail.kevivian.com` 的页面与 `/api/retail/**` 接口。

**不负责**：

- 用户/角色管理（Keycloak）；审计落库（经 `@Auditable` 由 `audit` 模块写入）。
- 真实平台/ERP 适配（二期）；分仓优化、补货审批、售后流程（二期）。
- 其他业务模块的内部实现；`retail` 不 import `alert` / `audit` / `ai` / `learn` / `site` / `notify` 的内部包。

**依赖方向**：`retail → platform, security`；`app → retail`。

**对外暴露**：仅 HTTP `/api/retail/**`；无跨模块 Java 端口。

## 2. 领域模型

实体（表见契约 §2）：`Dealer`、`RetailUserScope`、`InventoryNode`、`ChannelShop`、`Product`、`SkuMapping`、`RetailOrder`、`RetailOrderLine`、`InventoryBalance`、`InventoryLedger`、`StockReservation`、`Outbound`、`OutboundLine`、`DeliveryInstall`、`ErpOutbox`、`IntegrationInbox`。

端口：

| 端口 | 一期实现 | 说明 |
|---|---|---|
| `ChannelOrderPort` | `SimulationChannelAdapter` | 模拟渠道下单，转 `OrderIngestService` |
| `ErpGatewayPort` | `LocalErpAdapter` | 本地 ERP 镜像表读写；失败注入 |

状态机：

```mermaid
stateDiagram-v2
    [*] --> PENDING_REVIEW
    PENDING_REVIEW --> ALLOCATED: approve
    PENDING_REVIEW --> CANCELLED: cancel
    ALLOCATED --> FULFILLING: 生成出库
    ALLOCATED --> CANCELLED: cancel(释放锁库)
    FULFILLING --> COMPLETED: 签收
    COMPLETED --> [*]
    CANCELLED --> [*]
```

- 出库单：`CREATED → PICKING → PACKED → SHIPPED`；未发货可 `CANCELLED`。
- 锁库：`RESERVED → CONSUMED`（发货核销）或 `RESERVED → RELEASED`（取消释放）。
- 配送安装：`PENDING_APPOINTMENT → APPOINTED → DELIVERING → INSTALLING → SIGNED`；未签收可记 `EXCEPTION`。

不变量：`I-R1`…`I-R10`（见计划 §3.2，本册沿用）；新增 `I-R-11` 未映射 SKU 不得进入分配；`I-R-12` 经销商范围强制过滤。

## 3. 数据访问

- 余额条件扣减（单语句，禁止先查后改）：
  ```sql
  update retail_inventory_balance
     set reserved = reserved + :qty, updated_at = now()
   where node_id = :nodeId and sku_code = :skuCode
     and on_hand - reserved >= :qty;
  ```
  affected rows = 1 才成功，否则返回 `RETAIL_INSUFFICIENT_STOCK`。
- 释放 / 核销：按 `retail_stock_reservation` 状态条件更新，单语句。
- 余额 upsert：`insert ... on conflict (node_id, sku_code) do update`。
- 渠道订单幂等：`insert ... on conflict (channel, shop_id, external_order_no) do nothing`，冲突后查询已有订单返回 `created=false`。
- 映射查询：走 `(channel, shop_id, status)` 索引。
- 流水查询：按 `(node_id, sku_code, occurred_at desc)` 索引分页。
- 看板聚合：按 `status`/`created_at`、`shop_id`、`node_id` 索引限定范围；时间范围默认近 30 天，分页或聚合结果有上限。

## 4. 关键时序

### 4.1 订单接入与审核锁库

```mermaid
sequenceDiagram
    participant C as 模拟下单页
    participant API as RetailOrderController
    participant S as OrderService
    participant DB as PostgreSQL
    participant O as Outbox
    C->>API: POST /sim/channel-orders
    API->>S: ingest(command)
    S->>DB: insert retail_order on conflict do nothing
    alt 新订单
        S->>DB: 写订单行（erp_sku_code 解析或留空）
        S-->>C: 201 created=true
    else 重复订单
        S-->>C: 200 created=false（已有订单）
    end
    C->>API: POST /orders/{id}/approve
    API->>S: approve(id, actor)
    S->>DB: 校验映射 ACTIVE（任一未映射→422）
    S->>DB: 选工厂仓可用库存，条件扣减 reserved
    S->>DB: 写残锁库、RESERVE 流水、订单 ALLOCATED
    S->>O: 同事务写 ORDER_ALLOCATED
```

断言：重复接入不产生第二单、不重复锁库；未映射返回 422 且无锁库；`available >= 0`。

### 4.2 发货核销

仓管推进 `PICK → PACK → SHIP`；`SHIP` 时同事务：锁库 `CONSUMED`、余额 `on_hand -= qty, reserved -= qty`、`CONSUME` 流水、出库单 `SHIPPED`、订单 `FULFILLING`、outbox 写 `OUTBOUND_SHIPPED`。断言：`on_hand` 与流水一致；并发不会重复扣减。

### 4.3 取消与释放

仅 `PENDING_REVIEW` / `ALLOCATED` 可取消；`ALLOCATED` 取消时释放全部 `RESERVED` 锁库并写 `RELEASE` 流水；已发货返回 409。断言：重复取消幂等；锁库全部为 `RELEASED`。

### 4.4 ERP outbox 投递

业务事务内写 `retail_erp_outbox(status=PENDING)`；`@Scheduled` 批量取 `PENDING/RETRY`，调 `ErpGatewayPort`；成功 `SENT` 且写 `retail_local_erp_receipt`；失败 `retry_count+1`，未超阈值 `RETRY` + `next_retry_at`，超过 `DEAD`。断言：失败不回滚业务、不重复写流水；`fail-next` 注入后按预期重试。

### 4.5 经销商查看

登录经销商仅能查到绑定 `node_id` / `dealer_id` 的余额、流水、订单；访问他店资源返回 404/403 契约错误。断言：A 读不到 B 的任何数据。

## 5. 接口清单

见 `docs/retail/contract-v1.md §3` R-1…R-22（端点、权限、请求/返回要点）；权限见 §5。

## 6. 事务与一致性

- 事务只标在 service public 方法；Controller 无业务逻辑、无事务。
- 审核锁库、发货核销、取消释放各自单事务；outbox 同事务写入。
- 幂等键：`(channel, shop_id, external_order_no)`、`(source, idempotency_key)`、`(aggregate_type, aggregate_id, event_type)`、`(node_id, sku_code)`。
- 并发控制：条件更新 / 唯一索引 / `on conflict`；禁止 `synchronized` 与应用锁。
- 审计写入使用 `REQUIRES_NEW`（既有审计实现）。

## 7. 错误与审计点

- 错误码映射见契约 §4；模块内 `RetailExceptionHandler` 统一返回 `ApiError`。
- `@Auditable`：主数据/映射变更、模拟下单、审核、取消、入库、调整、出库推进、配送推进、ERP 同步/失败注入。
- 不审计：GET 查询、健康检查、401；403 由既有 `AccessDeniedAuditRecorder` 记录。
- 不记录请求体、token、完整 IP、密码。

## 8. 配置与运行

- 配置键见契约 §0.1；默认值进 `application.yaml`，服务器可覆盖（`APP_RETAIL_*`）。
- 模拟开关关闭时 `/api/retail/sim/**` 404；适配器模式 `http` 未实现时启动期校验失败，避免静默走错实现。
- 启动期 Flyway V26–V28；outbox 定时任务随应用启动，无额外中间件。
- 与 Keycloak：`triagedeck-spa` 追加 redirect URI；无 Token Exchange；与 Kafka：`retail.channel.orders` 主题可选，复用现有 broker。

## 9. 测试计划

| 类型 | 用例 | 覆盖 US | 覆盖 T | 「改坏必然红」的断言 |
|---|---|---|---|---|
| 单测 | 状态机合法/非法迁移 | US-R5/R6/R7 | R3–R5 | 非法迁移返回错误且数据不变 |
| 单测 | 数据范围解析 | US-R8 | R2/R3 | 经销商店 A 解析不到 B |
| 集成 | 并发锁库不超卖 | US-R3/R5 | R3 | `available >= 0`，成功数=可用量 |
| 集成 | 账本不变量 | US-R3/R6 | R3 | `on_hand == sum(qty_delta)` |
| 集成 | 重复订单/重复 Kafka 幂等 | US-R4 | R4 | 仅 1 单、不重复锁库 |
| 集成 | 未映射 SKU | US-R2 | R2/R4 | 422 且无锁库 |
| 集成 | 取消释放锁库 | US-R5 | R4 | 锁库全 `RELEASED` |
| 集成 | outbox 重试与 DEAD | US-R9 | R6 | 失败不回滚、不重复流水 |
| 集成 | 经销商数据隔离 | US-R8 | R2/R3 | 跨店 404/403 |
| 安全 | 领域隔离 | US-R13 | R1 | `learner` 访问 retail 403；零售角色访问 alert/audit/learn 403 |
| ArchUnit | 模块边界 | — | R1 | `retail` 不依赖其他业务模块内部 |
| 前端 | typecheck/build | US-R12 | R7 | 无 `any`、无 `@ts-ignore` |

验收命令：

```bash
./gradlew :retail:test :app:test
cd frontend && npm run typecheck && npm run build
python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py
```
