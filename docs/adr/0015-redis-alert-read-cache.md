# ADR-0015 告警读取使用 Redis 短 TTL 读穿缓存

- 状态：已决策并实施
- 日期：2026-12-04
- 影响：`alert` 模块活动告警列表与详情读取；Compose 缓存开关、Actuator metrics 暴露和 `security` 模块的访问控制

## 背景

告警读取目前直接查询 PostgreSQL。活动列表由 `AlertActiveRepository` 查询 `alerts_active`，按 `severity_rank DESC, last_seen_at DESC, id DESC` 排序，并支持 severity、source、keyword、last-seen 时间范围过滤；活动与历史详情由 `AlertDetailService` 查询，详情包含最近 20 条 `alert_event`。分页大小最大为 100。

仓库已有 Spring Data Redis 依赖、Compose Redis 服务和 `StringRedisTemplate`。Redis 现已用于可选的告警摄入队列（`alert:ingested`）及去重键（`alert:ingest:seen:*`），不能假设它是只存缓存的实例。

`docs/plan/Redis_alert.md` 中的 `alarmId`、`tenantId`、`projectId`、`triggerTime`、活动状态字段及按租户维护的索引不符合本仓库契约：本项目使用 UUID `id`，活动/历史分别存于 `alerts_active` / `alerts_history`，状态由所在表表达。原草案保留不改，本 ADR 记录贴合当前代码与契约的决策。

## 决策

1. **首期只做活动告警的读穿缓存**：仅缓存活动列表的明确白名单查询和活动单条详情。历史列表、历史详情、审计时间线及 `/api/alerts/severity-summary` 首期仍查询数据库；汇总端点已由单条 `GROUP BY severity` 查询，不先引入缓存。
2. **数据库仍是唯一权威数据源**：缓存 miss、缓存不可用、反序列化失败或缓存写入失败时，读取必须回源数据库并返回数据库结果。Redis 不可用不能导致告警读取接口失败。
3. **不维护物化告警模型**：不新增 Redis ZSet 全局/租户索引、级别计数、定时全量对账或本地/分布式锁；不把 Redis 当作列表排序或状态机的执行者。
4. **列表缓存采用完整查询结果缓存**，不能用 Redis 排序索引替代 SQL 的既有筛选、排序和 `total` 语义。首期白名单为无筛选的默认活动列表、`size=20`、`page=0..2`；含 keyword、时间范围或其他过滤条件的查询直接访问数据库。若基线证明其他查询重复率高，再另行扩展白名单。
5. **规范化查询键并隔离命名空间**：使用独立前缀 `triagedeck:alert:cache:v1:`；列表键包含活动列表代次、规范化查询条件的 SHA-256 摘要及分页参数。不得把原始 keyword 等参数直接放入 key。详情按告警 UUID 单独缓存，只缓存 `status=ACTIVE` 的详情；历史详情不缓存。
6. **缓存有效期与失效**：列表与活动详情初始 TTL 均为 10 秒，命中时不滑动续期。`AlertIngestService.ingest` 或 `AlertClearService.clear` 成功提交后，递增活动列表代次，并递增对应告警的详情代次；详情回填前后核对代次，期间有写入则不缓存旧结果。详情代次标记的保留时间须长于详情 TTL 与数据库查询上限之和，避免代次过早复用。失效回调失败只影响缓存新鲜度，必须有结构化日志和指标。TTL 限制缓存项存活时间，但 Redis 失效失败及并发在途读取意味着本方案不承诺严格的“提交到可见”时间上限。提交后失效不是可靠消息，不得宣称具备强一致性。
7. **缓存默认关闭并可整体回源**：新增应用级开关，默认关闭；关闭时完全走现有数据库路径。开启后，Redis 读取超时应短于正常接口预算，但不得为了缓存而盲目修改共享 Redis 客户端的全局超时——告警入口当前使用最长 60 秒的阻塞弹出，相关配置必须实测兼容。
8. **共享 Redis 的淘汰与容量须先过门槛**：禁止在现有共享 Redis 上直接设置 `allkeys-lru`。Redis key 前缀或 logical DB 不能隔离内存与淘汰策略，误淘汰 `alert:ingested` 可能丢弃待处理入口消息。启用前需核算最大缓存占用与入口队列余量并监控 OOM/eviction；若无法证明共享实例有足够隔离和余量，缓存应使用独立 Redis 实例，或暂不启用。缓存值需有序列化大小上限，超限只跳过缓存。
9. **不增加 DDL、依赖、API 契约或中间件类型**；不改变现有 Kafka/Redis 摄入模式及 `alert.cleared` 通知链路。

## 契约与代码改动清单

### 本 ADR 文档变更

- 新增本 ADR。
- 更新 `docs/00-index.md` 的 ADR 索引。
- 不修改原始草案 `docs/plan/Redis_alert.md`。

### 实现

- `alert`：`AlertReadCache` 在服务层缓存 `AlertSlice` / 活动 `AlertDetail`；列表仅缓存默认筛选、`size=20` 的前三页；缓存默认关闭，配置键 `app.alert.cache.enabled`，可通过环境变量 `APP_ALERT_CACHE_ENABLED=true` 开启。摄入/清除提交后通过事务事件更新代次；缓存 value 上限 256 KiB；缓存 read/write/invalidation 记录低基数 observation，错误时结构化记录并回源。
- 配置/部署：Compose 显式传递 `APP_ALERT_CACHE_ENABLED`（默认 `false`）与 `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE`（默认 `health,info`）；不修改 Redis 淘汰策略。共享实例容量、淘汰与入口队列隔离仍须在启用缓存前确认。
- 安全：`/actuator/metrics` 及其子路径只允许 `ROLE_admin`；这些 handler 从 MVC 默认拒绝拦截器中精确豁免，仍受 Spring Security 的 admin 门禁保护。metrics endpoint 默认不暴露。
- API/OpenAPI/前端：无预期契约变更；缓存命中与否对响应字段及权限校验不可见。

## 一致性与边界

- 活动写入是 upsert，重复 fingerprint 会更新 `last_seen_at`、severity、message、payload 和 occurrence count，因此成功摄入也必须触发活动列表与对应详情失效。
- 清除会在一个数据库事务中把告警从活动表移动到历史表。缓存失效只能在该事务提交后执行；回滚不得留下“已清除”的缓存视图。历史详情随后由现有 DB 读取路径返回。
- 进程可能在数据库提交后、Redis 失效前终止；因此不能保证严格的提交可见时限。代次核对可阻止成功失效后的在途旧读取污染新代次；若失效本身失败，缓存仍可能在其 TTL 内短暂过时。若业务要求强一致或严格提交可见时限，需另行设计可靠失效机制并评估持久化事件/DDL，不在本 ADR 范围内。
- 缓存只保存已经经过现有权限校验的读取结果；不得把缓存读放到授权之前，也不得改变 AI 的只读边界。
- 不采用“缓存 miss 时本地锁合并回源”；偶发并发 miss 允许重复执行只读 SQL，避免引入应用锁。

## 验收与测试

1. 已验证：`./gradlew :alert:test` 与 `./gradlew build` 通过。单测覆盖默认页命中/miss、过滤绕过、Redis 读取失败回源路径、代次变化时跳过旧回填及活动详情命中。
2. 尚未验证：真实 Redis 上 Lua 代次脚本与事务提交后监听、Redis 故障/超时的端到端行为，以及相同数据集/请求分布下 DB QPS、端点 P95、命中率、内存、`evicted_keys` 与 OOM 的负载对比。需要在开启缓存前完成。
3. Compose 默认仅暴露 `health,info`。在通过容量/淘汰验证并需查询时，可设置 `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,metrics`；metrics 路径要求 admin JWT。缓存 Observation 名为 `triagedeck.alert.cache`，可按 `cache.type=active_list`、`cache.result=hit` 过滤。
4. 已验证：`MetricsSecurityTest` 覆盖匿名请求拒绝、非 admin 拒绝、admin 可以访问未标注 `@RequirePermission` 的 metrics handler；`./gradlew :security:test --tests 'com.triagedeck.security.config.MetricsSecurityTest'` 通过。
5. 标准上线门槛仍是完成真实 Redis、容量/淘汰及故障测试后再灰度开启。2026-12-04，运维方明确授权对当前服务器暂时豁免该门槛；服务器 `.env` 已设 `APP_ALERT_CACHE_ENABLED=true`，但应用要等新 Compose 通过 `main` CD 部署后才会读取该变量。真实 Redis 与负载验证仍待完成；若 DB 负载无可测改善、陈旧超限或 Redis eviction/OOM 影响摄入，立即关闭开关回到 DB 读取；不得通过清库或更改数据结构回滚。

## 替代方案

- **初稿中的 Redis Hash + ZSet + 计数器 + 对账**：不采用。字段和租户维度与当前契约不符；对 severity/source/keyword/时间范围的过滤及 severity 优先排序难以由简单 ZSet 正确表达，且多份派生状态需要复杂一致性修复。
- **只用短 TTL、不做提交后失效**：不采用。清除和活动告警更新可能在整个 TTL 内继续返回旧结果；提交后失效成本低，能缩短正常情况下的可见延迟。
- **同步双写 Redis 作为事务的一部分**：不采用。Redis 与 PostgreSQL 无共同事务，写库回滚/Redis 成功会造成脏数据；Redis 故障也不应阻断权威数据写入。
- **首期缓存历史分页与详情**：暂不采用。历史查询条件较多，缓存空间/命中率尚无数据；先测量活动读取负载，再决定是否扩展。
- **现有共享 Redis 使用 `allkeys-lru`**：拒绝。淘汰策略不是按 key 前缀或 logical DB 隔离，可能淘汰入口队列数据。
- **不缓存**：作为回滚路径保留；若压测显示缓存收益不足以抵消运维复杂度，则不启用或撤销实现。

## 后果

- 正面：无需改数据库契约，缓存可丢弃；热点活动列表与详情可减少重复读取；Redis 故障能回退 PostgreSQL。
- 负面：活动写入会频繁失效列表，缓存收益取决于真实读写比；同一 Redis 上的容量/淘汰策略可能与摄入队列冲突；短 TTL 带来有限陈旧窗口；缓存序列化和失效路径需额外测试与监控。
- 取舍：先以默认活动列表及活动详情验证收益，不建设完整 Redis 告警投影；指标不达标时不扩展。

## 提交记录

- ADR 提案提交：`52379d3f40f4c1f4beb1281376bcb5421268dd36` — `docs(adr): 新增 Redis 告警缓存提案 [ai-assisted]`
- 缓存实现提交：`4d5d48057521fdcd947b91eddfbe2d71e230217d` — `feat(alert): 增加活动告警读穿缓存 [ai-assisted]`
- Compose 开关与 metrics 安全提交：`ccfb97d06ed382d09c59af687a479609c76be113` — `chore(compose): 配置告警缓存与 metrics 访问 [ai-assisted]`
