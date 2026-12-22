# 零售平台字段级契约 v1（retail-contract）

> 状态：v1.0 待确认（DDL 确认门）
> 本文件是零售模块字段、枚举、错误码、表结构、接口的字段级唯一真相。
> 通用约定（ID、时间、分页、错误 envelope、空值、命名）沿用 `docs/02b-contract.md §0`。

## 0. 通用

- 主键 `UUID`，由应用生成；时间列 `timestamptz`，JSON 为 ISO-8601 UTC 带 `Z`。
- 分页：`page`（0 基，默认 0，负数 400）、`size`（默认 20，上限 100）；返回 `{items,total,page,size}`，`items` 非 null。
- 错误响应：`{"code","message","traceId"}`；`traceId` 取 `X-Trace-Id` 或服务端生成。
- 请求体未知字段忽略；分页/排序类未知参数 400。
- 集合空数组；可空标量返回 `null`。

### 0.1 配置键

| 键 | 默认 | 说明 |
|---|---|---|
| `app.retail.site-url` | `https://retail.kevivian.com` | 零售前端地址 |
| `app.retail.channel.mode` | `simulation` | `simulation` \| `http`（二期） |
| `app.retail.erp.mode` | `local` | `local` \| `http`（二期） |
| `app.retail.simulation.enabled` | `true` | 关闭后 `/api/retail/sim/**` 返回 404 |
| `app.retail.outbox.retry-batch` | `50` | 每轮投递批量 |
| `app.retail.outbox.max-retry` | `5` | 超过进入 `DEAD` |
| `app.retail.outbox.poll-interval` | `10s` | 定时轮询间隔 |

## 1. 枚举

| 枚举 | 取值 |
|---|---|
| `NodeType` | `FACTORY_WAREHOUSE`, `DEALER_STORE` |
| `Channel` | `JD`, `TMALL`, `DOUYIN` |
| `AuthStatus` | `AUTHORIZED`, `UNAUTHORIZED` |
| `ScopeType` | `ALL`, `DEALER`, `NODE` |
| `ShopStatus` / 主数据状态 | `ACTIVE`, `DISABLED` |
| `OrderStatus` | `PENDING_REVIEW`, `ALLOCATED`, `FULFILLING`, `COMPLETED`, `CANCELLED` |
| `ReservationStatus` | `RESERVED`, `RELEASED`, `CONSUMED` |
| `BizType` | `INBOUND`, `OUTBOUND`, `ADJUST`, `RESERVE`, `RELEASE`, `CONSUME` |
| `OutboundStatus` | `CREATED`, `PICKING`, `PACKED`, `SHIPPED`, `CANCELLED` |
| `DeliveryStatus` | `PENDING_APPOINTMENT`, `APPOINTED`, `DELIVERING`, `INSTALLING`, `SIGNED`, `EXCEPTION` |
| `OutboxStatus` | `PENDING`, `SENT`, `RETRY`, `DEAD` |
| `InboxSource` | `CHANNEL`, `ERP` |
| `InboxStatus` | `RECEIVED`, `PROCESSED`, `FAILED` |

## 2. 表结构

> SQL 唯一副本落地于 `app/src/main/resources/db/migration/V26__retail_master.sql`、`V27__retail_order_inventory.sql`、`V28__retail_fulfillment_integration.sql`（DDL 确认后）。

### 2.1 主数据

- `retail_dealer`：`id uuid pk`、`code varchar(32) unique`、`name varchar(128)`、`region varchar(64)`、`status varchar(16)`、`created_at timestamptz`、`updated_at timestamptz`。
- `retail_inventory_node`：`id uuid pk`、`node_type varchar(24)`、`code varchar(32)`、`name varchar(128)`、`dealer_id uuid null`、`region varchar(64)`、`status varchar(16)`、`created_at`、`updated_at`；唯一 `(node_type, code)`；`dealer_id` 指向 `retail_dealer`。
- `retail_channel_shop`：`id uuid pk`、`channel varchar(16)`、`external_shop_id varchar(64)`、`name varchar(128)`、`auth_status varchar(16)`、`owner varchar(128) null`、`created_at`、`updated_at`；唯一 `(channel, external_shop_id)`。
- `retail_user_scope`：`id uuid pk`、`user_id varchar(255)`（Keycloak sub）、`scope_type varchar(16)`、`dealer_id uuid null`、`node_id uuid null`、`created_at`；唯一 `(user_id, scope_type, dealer_id, node_id)`；检查 `scope_type='ALL'` 时两 id 为空，`DEALER` 时 `dealer_id` 非空，`NODE` 时 `node_id` 非空。

### 2.2 商品

- `retail_product`：`id uuid pk`、`erp_sku_code varchar(64) unique`、`name varchar(128)`、`spec varchar(128) null`、`unit varchar(16)`、`status varchar(16)`、`created_at`、`updated_at`。
- `retail_sku_mapping`：`id uuid pk`、`channel varchar(16)`、`shop_id uuid`、`external_sku varchar(64)`、`erp_sku_code varchar(64)`、`status varchar(16)`、`created_at`、`updated_at`；唯一 `(channel, shop_id, external_sku)`；索引 `(channel, shop_id, status)`。

### 2.3 订单与库存

- `retail_order`：`id uuid pk`、`channel varchar(16)`、`shop_id uuid`、`external_order_no varchar(64)`、`status varchar(24)`、`buyer_name varchar(64) null`、`receiver_region varchar(64) null`、`cancel_reason varchar(255) null`、`created_at`、`updated_at`；唯一 `(channel, shop_id, external_order_no)`；索引 `(status, created_at)`、`(shop_id, created_at)`。
- `retail_order_line`：`id uuid pk`、`order_id uuid`、`line_no int`、`external_sku varchar(64)`、`erp_sku_code varchar(64) null`、`qty int`（>0）、`allocated_node_id uuid null`、`created_at`；唯一 `(order_id, line_no)`。
- `retail_inventory_balance`：`id uuid pk`、`node_id uuid`、`sku_code varchar(64)`、`on_hand int`、`reserved int`、`updated_at`；唯一 `(node_id, sku_code)`；检查 `on_hand >= 0`、`reserved >= 0`、`reserved <= on_hand`。
- `retail_inventory_ledger`：`id uuid pk`、`node_id uuid`、`sku_code varchar(64)`、`biz_type varchar(16)`、`biz_no varchar(64)`、`qty_delta int`、`on_hand_after int`、`reserved_after int`、`operator_id varchar(255)`、`occurred_at timestamptz`、`trace_id varchar(64) null`；索引 `(node_id, sku_code, occurred_at desc)`、`(biz_no)`。
- `retail_stock_reservation`：`id uuid pk`、`order_id uuid`、`order_line_id uuid`、`node_id uuid`、`sku_code varchar(64)`、`qty int`（>0）、`status varchar(16)`、`created_at`、`updated_at`；唯一 `(order_id, order_line_id, node_id, sku_code)`；索引 `(order_id, status)`。

### 2.4 履约

- `retail_outbound`：`id uuid pk`、`outbound_no varchar(64) unique`、`order_id uuid`、`node_id uuid`、`status varchar(16)`、`carrier varchar(64) null`、`tracking_no varchar(128) null`、`shipped_at timestamptz null`、`created_at`、`updated_at`；索引 `(order_id)`、`(status, created_at)`。
- `retail_outbound_line`：`id uuid pk`、`outbound_id uuid`、`order_line_id uuid`、`sku_code varchar(64)`、`qty int`（>0）；唯一 `(outbound_id, order_line_id)`。
- `retail_delivery_install`：`id uuid pk`、`outbound_id uuid unique`、`status varchar(24)`、`appointment_at timestamptz null`、`delivered_at timestamptz null`、`installed_at timestamptz null`、`signed_at timestamptz null`、`exception_type varchar(32) null`、`remark varchar(255) null`、`created_at`、`updated_at`。

### 2.5 集成

- `retail_erp_outbox`：`id uuid pk`、`aggregate_type varchar(32)`、`aggregate_id uuid`、`event_type varchar(32)`、`payload jsonb`、`status varchar(16)`、`retry_count int default 0`、`next_retry_at timestamptz null`、`last_error varchar(512) null`、`created_at`、`updated_at`；唯一 `(aggregate_type, aggregate_id, event_type)`；索引 `(status, next_retry_at)`。
- `retail_integration_inbox`：`id uuid pk`、`source varchar(16)`、`idempotency_key varchar(128)`、`payload jsonb`、`status varchar(16)`、`received_at`、`processed_at timestamptz null`；唯一 `(source, idempotency_key)`。
- `retail_local_erp_product`：`id uuid pk`、`erp_sku_code varchar(64) unique`、`name varchar(128)`、`spec varchar(128) null`、`unit varchar(16)`、`status varchar(16)`、`updated_at`。
- `retail_local_erp_receipt`：`id uuid pk`、`outbox_id uuid`、`aggregate_type varchar(32)`、`aggregate_id uuid`、`event_type varchar(32)`、`payload jsonb`、`received_at`；索引 `(aggregate_type, aggregate_id)`。

## 3. 接口

> 统一前缀 `/api/retail`。错误码见 §4。权限列为 Casbin `obj=retail, act=...`。

| 编号 | 方法路径 | 权限 | 请求要点 | 返回要点 |
|---|---|---|---|---|
| R-1 | `GET /me` | `read` | — | `{userId, username, roles[], scopeType, dealerId?, nodeId?, permissions[]}` |
| R-2 | `GET/POST /dealers` | `read` / `configure` | `{code,name,region}` | 经销商 view 列表 / 创建结果 |
| R-3 | `GET/POST /nodes` | `read` / `configure` | `{nodeType,code,name,dealerId?,region}` | 节点 view |
| R-4 | `GET/POST /shops` | `read` / `configure` | `{channel,externalShopId,name,authStatus,owner?}` | 网店 view |
| R-5 | `GET/POST /sku-mappings` | `read` / `write` | `{channel,shopId,externalSku,erpSkuCode}` | 映射 view；重复 409 |
| R-6 | `POST /channel/orders/ingest` | `ingest` | `{channel,shopId,externalOrderNo,lines:[{externalSku,qty}],receiverRegion?,buyerName?}` | `{orderId,status,created,lines[]}`；重复返回已存在 `created=false` |
| R-7 | `GET /orders`、`GET /orders/{id}` | `read` | 筛选 `status,channel,shopId,nodeId` + 分页 | 订单 view / detail |
| R-8 | `POST /orders/{id}/approve` | `write` | — | 订单 view（`ALLOCATED`）；未映射 422；库存不足 409 |
| R-9 | `POST /orders/{id}/cancel` | `write` | `{reason?}` | 订单 view（`CANCELLED`）；已发货 409 |
| R-10 | `GET /inventory/balances` | `read` | `nodeId?,skuCode?` + 分页 | 余额 view。`available = onHand - reserved` |
| R-11 | `GET /inventory/ledger` | `read` | `nodeId?,skuCode?,bizType?` + 分页 | 流水 view |
| R-12 | `POST /inventory/inbound` | `write` / `store_operate` | `{nodeId,skuCode,qty,bizNo?}` | 余额 view + 流水 id；`onHand += qty` |
| R-13 | `POST /inventory/adjust` | `write` / `store_operate` | `{nodeId,skuCode,qtyDelta,remark}` | 余额 view + 流水 id；结果非负否则 409 |
| R-14 | `GET /outbounds` | `read` | `status?,orderId?` + 分页 | 出库单 view |
| R-15 | `POST /outbounds/{id}/advance` | `fulfill` | `{action: PICK\|PACK\|SHIP, carrier?, trackingNo?}` | 出库单 view；发货核销锁库 |
| R-16 | `GET /deliveries`、`POST /deliveries/{id}/advance` | `read` / `fulfill` | `{action: APPOINT\|DELIVER\|INSTALL\|SIGN\|EXCEPTION, appointmentAt?, exceptionType?, remark?}` | 配送安装 view；签收后订单 `COMPLETED` |
| R-17 | `GET /dashboard/summary` | `read` | — | `{orderTotal,pendingShipment,stockOnHand,stockAvailable,shortage[],overdueOrders[],byChannel[],byNode[]}` |
| R-18 | `POST /erp/mock/sync-products` | `configure` | — | `{synced,created,updated}` |
| R-19 | `POST /sim/channel-orders` | `configure` | `{channel,shopId,externalOrderNo?,lines,duplicate?}` | 同 R-6；`duplicate=true` 再提交一次验证幂等 |
| R-20 | `POST /sim/erp/fail-next` | `configure` | `{count}` | `{failuresRemaining}` |
| R-21 | `GET /erp/outbox`、`GET /erp/receipts` | `read` | 分页 | outbox view / 本地 ERP 回执 view |
| R-22 | `GET /local-erp/products` | `configure` | — | 本地 ERP 商品目录 |

数据范围：R-2~R-4 仅 `ALL` 可写；R-10/R-11/R-14/R-15/R-16/R-17 结果按当前用户范围过滤；经销商只能对绑定店面 `inbound`/`adjust`，且 `qtyDelta` 不得为负（销售出库另走 `store_operate` 的出库接口，二期扩展）。

## 4. 错误码

| code | HTTP | 场景 |
|---|---|---|
| `RETAIL_VALIDATION_FAILED` | 400 | 参数/分页非法 |
| `RETAIL_DATA_SCOPE_FORBIDDEN` | 403 | 越权访问数据范围 |
| `RETAIL_ORDER_NOT_FOUND` | 404 | 订单不存在或不在范围 |
| `RETAIL_NOT_FOUND` | 404 | 主数据/映射/商品不存在 |
| `RETAIL_SIMULATION_DISABLED` | 404 | 模拟开关关闭 |
| `RETAIL_INVALID_STATE_TRANSITION` | 409 | 非法状态迁移 |
| `RETAIL_INSUFFICIENT_STOCK` | 409 | 可用库存不足 |
| `RETAIL_DUPLICATE_MAPPING` | 409 | 重复映射 |
| `RETAIL_SKU_UNMAPPED` | 422 | 平台 SKU 未映射 |
| `RETAIL_ERP_UNAVAILABLE` | 503 | ERP 适配器不可用（二期 http 模式） |

## 5. 权限与领域隔离

`security/src/main/resources/casbin/policy.csv` 增量：

| 角色 | 策略 |
|---|---|
| `admin` | `retail, read/write/ingest/fulfill/store_operate/configure` |
| `retail-operator` | `retail, read`、`retail, write`、`retail, ingest` |
| `retail-warehouse` | `retail, read`、`retail, fulfill` |
| `retail-dealer` | `retail, read`、`retail, store_operate` |

- 受管角色白名单 `JwtRoleConverter.MANAGED_ROLES` 需加入上述三个角色。
- 零售角色不得获得 `alert` / `audit` / `ai` / `learn` / `guestbook` / `weather` / `casbin` 权限；`learner` 不得获得 `retail` 权限。
- 跨领域访问需单独申请，以 ADR + `policy.csv` 增量落地。

## 6. 脱敏与日志

- 订单 `buyerName` 列表返回脱敏（保留首尾字符），详情对非 `ALL` 范围同样脱敏。
- 日志键值对风格；不打印 token、请求体、完整 IP、密码。
