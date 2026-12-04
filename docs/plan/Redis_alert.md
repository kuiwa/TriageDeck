# TriageDeck 告警缓存方案（Redis）

结论：Redis 只做告警层的热数据，不做权威存储。活动告警走「写时同步更新」，历史告警走「读时懒加载回填」，审计时间线本次不接入缓存。

**三张表的位置**

- **活动告警**：必做。状态高频变化，看板持续刷新，缓存详情、索引、计数。

- **历史告警**：只缓存热点。常用分页和经常被点开的单条详情，复杂筛选直接打库。

- **审计时间线**：本次不做。审计要求不可篡改、出错代价高，访问又偏冷，收益覆盖不了风险。

Kafka 保持不变，继续负责事件接入和分发，不改成缓存通道，也不承担告警状态存储。

# 范围与前提

## 本次做

- 活动告警：详情 Hash、全局与租户索引 ZSet、按级别计数 Hash。

- 活动告警：告警新增、ACK、恢复、关闭四类状态变更的缓存同步。

- 历史告警：白名单分页结果缓存 \+ 单条详情回填缓存。

- 配套：TTL 兜底、定时对账、Redis 故障降级开关、监控指标。

## 本次不做

- 审计时间线的任何缓存，包括概览。

- 历史告警全量缓存，以及任意筛选组合的缓存。

- 深度翻页缓存（超过第 3 页不缓存）。

- 为缓存引入额外中间件，优先用 Spring Data Redis 自带能力和 Lua。

## 前提假设

下面几条如果和实际表结构不符，key 和字段要跟着调整，主体链路不变。

- 告警有全局唯一 **alarmId**，活动表和历史表共用同一个 ID，关闭时只做表间迁移。

- 告警带 **tenantId**，项目维度是可选筛选条件。

- 状态至少覆盖 TRIGGERED、ACKED、RECOVERED、CLOSED，活动表只保留未关闭的记录。

- DB 是唯一真相源，Redis 随时可以整体清空，清空只会变慢，不会丢数据。

# 职责分工

Redis 的边界要卡死，否则后面会出现「拿缓存当库用」的写法，再想改结构就难了。

|组件|职责|不做什么|
|---|---|---|
|Kafka|事件接入、消费分发、削峰|不存告警状态，不做查询入口|
|规则引擎|判定是否告警、抑制重复触发|不直接写 Redis|
|DB|权威数据、状态机、审计留痕|不承担高频列表查询|
|Redis|活动告警视图、热点历史、计数|不做唯一存储，不可作为数据源|
|API / 前端|优先读 Redis，miss 回源|不直接批量扫库|

# 缓存设计

## 活动告警：详情 \+ 索引 \+ 计数

活动告警不能只按 ID 存一份，列表页要「按时间倒序、按租户过滤」，所以拆成三层。

1. **详情** alarm:active:detail:\{alarmId\}，Hash，一个字段一个属性，TTL 30 分钟，每次更新刷新。

2. **索引** alarm:active:idx:all 和 alarm:active:idx:tenant:\{tenantId\}，ZSet，member 是 alarmId，score 是 triggerTime 毫秒。两个都要维护，只建一个会在租户过滤时退化成分页扫全量。

3. **计数** alarm:active:stats:\{tenantId\}，Hash，字段按 critical、high、medium、low 存未关闭数量，看板直接读，不再 count 库。

恢复或关闭的告警，从两个索引 **ZREM** 掉，详情保留一个短 TTL（10 分钟）再自然过期，避免详情页立刻查不到。

## 历史告警：只缓存两种

- **分页结果** alarm:history:page:\{tenantId\}:\{queryHash\}:\{page\}:\{size\}，String 存 JSON，TTL 10 分钟。

- **单条详情** alarm:history:detail:\{alarmId\}，TTL 2 小时，被点开一次就回填。

只缓存三类查询：默认排序、最近 30 天、前 3 页。其余筛选组合不缓存，直接查库。**queryHash 用规范化后的筛选条件做 SHA\-1**，不要拼原始字符串，避免 key 过长和组合爆炸。

## Key 一览

|Key 模板|类型|内容|TTL|
|---|---|---|---|
|alarm:active:detail:\{alarmId\}|Hash|告警全字段|30 分钟，更新刷新|
|alarm:active:idx:all|ZSet|alarmId / triggerTime|无，靠对账清理|
|alarm:active:idx:tenant:\{tenantId\}|ZSet|alarmId / triggerTime|无，靠对账清理|
|alarm:active:stats:\{tenantId\}|Hash|各级别未关闭数|10 分钟|
|alarm:history:page:\{tenantId\}:\{queryHash\}:\{page\}:\{size\}|String|分页 JSON|10 分钟±随机|
|alarm:history:detail:\{alarmId\}|Hash|历史详情|2 小时|
|alarm:null:\{bizKey\}|String|空值标记|60 秒|

## 活动告警字段

字段只放列表和详情真正要用的，别把整表搬进来，改字段结构要跟着改代码。

```json
{
  "alarmId": "a-1024",
  "tenantId": "t-100",
  "projectId": "p-7",
  "level": "CRITICAL",
  "status": "TRIGGERED",
  "title": "订单服务超时率超阈值",
  "resource": "order-service / prod",
  "ruleId": "r-33",
  "triggerTime": 1764816000000,
  "lastTriggerTime": 1764816120000,
  "ackBy": null,
  "ackTime": null,
  "closeTime": null,
  "version": 3
}
```

# 写链路

## 新增告警

1. Kafka 消费事件，规则引擎判定命中。

2. DB 插入活动告警，拿到 alarmId 和 triggerTime。

3. 事务提交后执行缓存写入，不能在提交前写，否则回滚会留下脏缓存。

4. 写详情、ZADD 两个索引、HINCRBY 计数。

第 3 步用 **@TransactionalEventListener\(phase = AFTER\_COMMIT\)** 触发，不要在 service 方法里直接写 Redis。

```java
@Component
public class AlarmCacheWriter {

    private final StringRedisTemplate redis;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(AlarmChangedEvent e) {
        try {
            switch (e.type()) {
                case TRIGGERED, UPDATED -> writeActive(e);
                case ACKED -> patchState(e);
                case RECOVERED, CLOSED -> removeActive(e);
            }
        } catch (Exception ex) {
            log.warn("alarm cache write failed, alarmId={}", e.alarmId(), ex);
        }
    }

    private void writeActive(AlarmChangedEvent e) {
        String detailKey = "alarm:active:detail:" + e.alarmId();
        redis.execute(upsertScript, List.of(detailKey),
                String.valueOf(e.triggerTime()), "1800",
                "status", e.status(), "level", e.level(), "version", String.valueOf(e.version()));

        double score = e.triggerTime();
        redis.opsForZSet().add("alarm:active:idx:all", e.alarmId(), score);
        redis.opsForZSet().add("alarm:active:idx:tenant:" + e.tenantId(), e.alarmId(), score);
    }
}
```

## ACK / 恢复 / 关闭

1. DB 更新状态和对应时间字段。

2. 提交后更新详情的 status、ackBy、ackTime 等字段。

3. 恢复和关闭：ZREM 两个索引，计数对应级别减一（只对原本未关闭的减）。

4. ACK 只改状态，索引不动，因为告警还活跃，前端还要继续看。

## 防旧数据覆盖

同一个告警可能被多条事件并发更新，比如连续触发叠加同时 ACK，后到的旧事件会把新状态盖回去。用 triggerTime 做单调校验，交给 Lua 保证原子。

```lua
local key  = KEYS[1]
local ts   = tonumber(ARGV[1])
local ttl  = tonumber(ARGV[2])
local seen = tonumber(redis.call('HGET', key, 'triggerTime') or '0')

if ts < seen then
  return 0
end

local i = 3
while i <= #ARGV do
  redis.call('HSET', key, ARGV[i], ARGV[i + 1])
  i = i + 2
end
redis.call('HSET', key, 'triggerTime', ts)
redis.call('EXPIRE', key, ttl)
return 1
```

Java 侧用 DefaultRedisScript 执行，返回 0 说明被丢弃，记一条 warn 日志，不要重试。

# 读链路

## 活动告警列表

1. ZREVRANGEBYSCORE 拉 alarmId 列表，用 score 游标分页，不用 offset 深翻。

2. pipeline 批量 HGETALL 详情，禁止循环单条打 Redis。

3. 有 ID 缺详情的，只回源 DB 补这几条并回填，不要整页回源。

4. 索引为空，或单页缺失超过一半，回源 DB 并重建租户索引。

```java
public List<AlarmView> listActive(String tenantId, long maxScore, int size) {
    String idx = "alarm:active:idx:tenant:" + tenantId;
    Set<String> ids = redis.opsForZSet()
            .reverseRangeByScore(idx, 0, maxScore, 0, size);

    if (CollectionUtils.isEmpty(ids)) {
        return loadFromDbAndRebuild(idx, tenantId, maxScore, size);
    }

    List<Object> pipe = redis.executePipelined((RedisCallback<Object>) conn -> {
        ids.forEach(id -> conn.hashCommands().hGetAll(
                ("alarm:active:detail:" + id).getBytes(StandardCharsets.UTF_8)));
        return null;
    });

    List<AlarmView> views = toViews(ids, pipe);
    return fillMissing(views, tenantId);
}
```

## 单条详情

先读 alarm:active:detail，miss 再读 alarm:history:detail，两个都没有才查库，回填对应 key，TTL 按来源区分：活动 30 分钟，历史 2 小时。

## 历史分页

1. 判断是否命中白名单（默认排序、30 天内、前 3 页）。

2. 不命中：直接查库，不写缓存，也不回填。

3. 命中：先读 page key，miss 查库回填，回填前写空值标记防穿透。

# 一致性与兜底

## 两种模式分开用

活动告警写多读多、要求快，用 **写时更新**；历史告警读多写少，用 **读时回填**。两种都不要用「先删缓存再写库」，活动告警会留出一段空窗被旧数据回填，反而更脏。

## TTL 兜底

TTL 不是控制新鲜度的，是兜住更新失败。活动详情 30 分钟，索引不设 TTL 但靠对账任务清理孤儿 member。

## 定时对账

- 每 5 到 10 分钟跑一次，取 DB 里最近更新过的活动告警，比对 detail 的 triggerTime，落后就覆盖。

- 清理孤儿：索引里的 member 在 detail 和 DB 都不存在的，ZREM。

- 计数重算：按租户 count 一次库，直接覆盖 stats，修正 HINCRBY 的漂移。

对账任务要能开关、能限流，避免和业务抢 Redis。

## 穿透与击穿

- 查询不存在的告警时写 \_\_NULL\_\_ 标记，TTL 60 秒，避免反复打库。

- 租户索引 miss 时，用本地锁合并同一租户的并发回源，不要让 50 个请求同时查库。

- page key 的 TTL 在 8 到 12 分钟之间随机，避免同一时刻集体失效。

# 故障降级

Redis 只做加速，不允许成为单点。

1. 所有 Redis 操作包 try/catch，异常只打日志，业务继续走 DB。

2. 加整体开关 alarm\.cache\.enabled，线上出问题直接关，读路径全部回源。

3. 超时控制 2 秒以内，批量操作用 pipeline，禁止在循环里单条 get。

4. Redis 不可用时，写路径跳过缓存更新，等对账任务自己补。

```yaml
alarm:
  cache:
    enabled: true
    active-ttl: 30m
    history-ttl: 2h
    page-ttl: 10m
    reconcile-cron: "0 */10 * * * *"

spring:
  data:
    redis:
      host: ${REDIS_HOST}
      port: 6379
      timeout: 2s
      lettuce:
        pool:
          max-active: 16
          max-idle: 8
          min-idle: 2
```

# 内存与淘汰

- 活动告警数量可控，只有未关闭的才在池子里；历史分页靠 TTL 自然淘汰。

- 淘汰策略用 allkeys\-lru，前提是实例上只放缓存数据。

- 如果还要放其他业务的 key，改成独立 db index 或强前缀，并定期巡检 key 数量。

- 上线前压一次，按最坏情况估 key 数和 value 大小，给出 maxmemory。

# 实施计划

分三步，每步都能独立上线、独立回滚，不要一次全改。

|阶段|内容|验收|
|---|---|---|
|一|活动告警详情、双索引、计数，写时更新，AFTER\_COMMIT 触发|看板 P95 下降，DB QPS 下降，对账无漂移|
|二|TTL 兜底、对账任务、降级开关、监控指标|手动停 Redis，功能可用只变慢|
|三|历史告警分页白名单、单条详情回填|命中率达标，key 数量保持稳定|

每步上线前先埋开关，默认关闭，灰度没问题再打开，回滚不改代码。

# 待确认

- 活动告警列表是否需要项目维度索引，还是只按租户过滤就够。

- 状态机里有没有 SUPPRESSED、ESCALATED 这类中间态，会影响计数的口径。

- 历史告警单表量级和最近 30 天的命中占比，决定白名单要不要放宽到 60 天。

- Redis 是独立实例还是和其他业务共用一个实例，决定淘汰策略能不能直接用 allkeys\-lru。

> （注：部分内容由豆包工作 AI 生成）
