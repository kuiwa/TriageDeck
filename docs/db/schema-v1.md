# 数据库说明 v1（schema-v1）

> 状态：v0.9 待评审。**逐列定义见 `02b-contract.md §2`**，本文件只做 ER、索引用途、造数与校验清单。
> SQL 唯一副本：`app/src/main/resources/db/migration/V1__init.sql`（T01 落地，按契约 §2 逐列生成）；后续为 `V2__weather_observation.sql`、`V3__site_visit.sql`、`V4__guestbook_message.sql`、`V5__learn.sql`（学习中心，含唯一用到的扩展 `pg_trgm`）、`V6__learn_textbook_job.sql`（教材解析任务，ADR-0041）、`V7__learn_import_v2.sql`（教材导入 v2，ADR-0045）、`V8__learn_task_unit.sql`（任务单元 `unit_no` 与标注题型 `question_type`，ADR-0050）、`V9__learn_task_unit_label.sql`（任务单元标签 `unit_label`，ADR-0051）、`V10__learn_annotation_status_exam_date.sql`（标注题目状态 `status` 与做题日期 `exam_date`，ADR-0052）、`V11__learn_image_diagnostics.sql`（每图 OCR/管线诊断快照列，ADR-0054）、`V12__learn_task_controls.sql`（任务识别次数 `analysis_count`、图片识别标记 `analyzed_at`、标注 `auto_status`，ADR-0056）、`V13__learn_annotation_deleted_status.sql`（标注状态增加 `DELETED`，ADR-0057）、`V14__learn_task_deprecated.sql`（任务废弃标记，ADR-0061）、`V15__learn_annotation_question_text.sql`（完整题目原文，ADR-0062）、`V16__learn_grade_effective_per_subject.sql`（每学科唯一生效年级，ADR-0067）、`V17__learn_question_versions_merge_order.sql`（题目修改版本/当前版本/合并目标/排序，ADR-0073/0074）。

## 1. ER 概览

```mermaid
erDiagram
  alerts_active ||--o{ alert_event : "alert_id（无 FK，跨表移动）"
  alerts_active ||--o| alerts_history : "同 id 只能在一侧（不变量 I-H1）"
  audit_event }o--|| audit_event : "无外键，靠 occurred_at 排序混排"
  notification }o--|| alerts_active : "逻辑引用 alertId"
  keycloak_cursor {
    varchar id PK
    bigint last_event_time
  }
  processed_event {
    varchar consumer_group PK
    varchar topic PK
    int partition_no PK
    bigint record_offset PK
  }
  alerts_active {
    uuid id PK
    char fingerprint UK
    varchar severity
    int occurrence_count
  }
  alerts_history {
    uuid id PK
    timestamptz cleared_at
    varchar cleared_by
  }
  site_visit {
    date visit_date PK
    bigint visits
  }
  guestbook_message {
    uuid id PK
    varchar author
    varchar author_subject
    varchar content
    timestamptz created_at
  }
```

> `audit_event }o--|| audit_event` 是为表达「同表时间线」，实际不建自关联外键。

### 1.1 学习中心 ER（V5，ADR-0037）

```mermaid
erDiagram
  learn_profile {
    varchar subject PK
    varchar role
  }
  learn_child ||--o{ learn_child_grade : "child_id"
  learn_child ||--o{ learn_upload_task : "child_id"
  learn_child_grade ||--o{ learn_upload_task : "grade_id（可空）"
  learn_textbook ||--o{ learn_textbook_chapter : "textbook_id"
  learn_textbook_chapter ||--o{ learn_textbook_chapter : "parent_id"
  learn_textbook_chapter ||--o{ learn_knowledge_point : "chapter_id"
  learn_textbook ||--o{ learn_textbook_chunk : "textbook_id"
  learn_textbook_chapter ||--o{ learn_textbook_chunk : "chapter_id"
  learn_knowledge_point ||--o{ learn_textbook_chunk : "knowledge_point_id（可空）"
  learn_upload_task ||--o{ learn_task_image : "task_id"
  learn_upload_task ||--o{ learn_annotation : "task_id"
  learn_task_image ||--o{ learn_annotation : "image_id"
  learn_textbook_chapter ||--o{ learn_annotation : "chapter_id（可空）"
  learn_knowledge_point ||--o{ learn_annotation : "knowledge_point_id（可空）"
  learn_upload_task ||--o| learn_summary : "task_id"
  learn_child ||--o{ learn_stage_report : "child_id"
  learn_stage_report ||--o{ learn_stage_report_task : "report_id"
  learn_upload_task ||--o{ learn_stage_report_task : "task_id"
```

- `learn_child_grade` 用部分唯一索引 `uq_learn_child_grade_effective (child_id) WHERE effective` 保证「同一孩子只有一个生效年级」。
- 教材检索只用 `pg_trgm`（`idx_learn_chunk_trgm`），不引入 pgvector；切片表 `char_count` 限制 1..2000。
- 图片二进制不入库：`learn_task_image.storage_path` 指向 `app.learn.upload-dir` 下的相对路径。

## 2. 表职责一览

| 表 | 谁写 | 谁读 | 生命周期 |
|---|---|---|---|
| `alerts_active` | alert（upsert） | alert、ai（经端口） | 行被清除时删除 |
| `alerts_history` | alert（移动时 insert） | alert、ai、audit（快照 SPI） | 只增不改 |
| `alert_event` | alert（每次上报） | alert（详情/证据） | 每告警保留最近 50 条 |
| `audit_event` | audit（`AuditWriter` 唯一入口） | audit（列表/导出） | 只增不改（二期留存策略） |
| `processed_event` | alert/notify（同事务） | 同左（幂等判定） | 本期不清理 |
| `keycloak_cursor` | audit（采集） | audit | 单行，只前进 |
| `notification` | notify | 验收查询 | 只增 |
| `weather_observation` | alert（采集运行时写入） | alert（天气消费者幂等判定、恢复判断） | 按保留策略裁剪 |
| `site_visit` | site（官网匿名上报） | site（首页展示） | 一天一行，只增 |
| `guestbook_message` | site（登录用户） | site（admin 列表） | 只增不改 |

### 2.1 学习中心表职责

| 表 | 职责 | 关键索引 |
|---|---|---|
| `learn_profile` | 自述昵称与身份（家长/老师/学生） | PK `subject` |
| `learn_child` | 一个用户多个孩子 | `idx_learn_child_owner` |
| `learn_child_grade` | 孩子的年级/教材绑定，唯一生效 | `uq_learn_child_grade_effective`、`uq_learn_child_grade_key` |
| `learn_textbook` | 教材元数据（BUILTIN / UPLOADED） | `uq_learn_textbook_key` |
| `learn_textbook_chapter` | 章节树 + 物化 `path` | `idx_learn_chapter_textbook` |
| `learn_knowledge_point` | 知识点 | `uq_learn_knowledge_point_code` |
| `learn_textbook_chunk` | RAG 切片 | `idx_learn_chunk_trgm`（GIN trigram）、`idx_learn_chunk_textbook` |
| `learn_upload_task` | 上传/分析任务与进度（`unit_no` V8、`unit_label` V9、`exam_date` 做题日期 V10） | `idx_learn_upload_task_owner` |
| `learn_task_image` | 图片元数据（不入库二进制）+ 识别诊断快照（V11） | `uq_learn_task_image_ordinal` |
| `learn_annotation` | 归一化标注框 + 章节/知识点 + 题型 `question_type`（V8）+ 状态 `status`（V10）+ 完整题目（V15）+ 修改版本/合并/排序（V17） | `idx_learn_annotation_task`、`idx_learn_annotation_image` |
| `learn_summary` | 单任务总结（一任务一行） | PK `task_id` |
| `learn_stage_report` / `learn_stage_report_task` | 阶段汇总与选中任务 | `idx_learn_stage_report_owner` |
| `learn_textbook_job` | 教材 docx/pdf 解析任务（进度、失败原因、草稿 JSON） | `idx_learn_textbook_job_owner` |

## 3. 索引与查询对应

| 索引 | 表 | 支撑的查询 |
|---|---|---|
| `uq_alerts_active_fingerprint` | active | upsert 冲突目标（去重） |
| `idx_alerts_active_sort` | active | `#1` 默认排序 `severity_rank desc, last_seen_at desc` |
| `idx_alerts_active_source` | active | `#1` `source` 多值筛选 |
| `idx_alerts_active_lastseen` | active | `#1` 时间范围 |
| `pk_alerts_history` | history | `#4` 幂等主键、`#3` 按 id 回查 |
| `idx_alerts_history_cleared` | history | `#2` 默认排序与分页 |
| `idx_alerts_history_cleared_by` | history | `#2` 按处理人 |
| `idx_alerts_history_source` | history | `#2` 按来源 |
| `idx_alert_event_alert` | event | `#3` 最近 20 条事件 |
| `idx_audit_event_time` | audit | `#6/#7` 时间范围 + 倒序（NFR-04） |
| `idx_audit_event_actor` | audit | `#6` 按操作人 |
| `idx_audit_event_action` | audit | `#6` 按动作 |
| `idx_audit_event_outcome` | audit | `#6` 按结果 |
| `uq_audit_event_source_event` | audit | 采集幂等（部分唯一） |
| `pk_processed_event` | processed | 消费幂等 |
| `uq_weather_observation_collection_id` | weather_observation | `collectionId` 逻辑幂等 |
| `idx_weather_observation_location` | weather_observation | 按地点 + 观测时间查询 |
| `idx_notification_alert` | notification | 验收查询 |
| `pk_site_visit` | site_visit | upsert 冲突目标（按日自增） |
| `idx_guestbook_message_created` | guestbook_message | `#23` 管理员分页倒序 |

未建索引的查询及理由：

- `#2 keyword ILIKE '%kw%'`：无 B-tree 可用；10 万行实测 <1s 则保留，否则提 ADR 上 `pg_trgm`。
- `#2` 的 `severity` 筛选走 `cleared_at` 索引后再过滤（历史表体量远小于审计表，可接受）。

## 4. 关键 SQL 索引（实现时直接引用）

| 场景 | 位置 |
|---|---|
| upsert 去重 + 事件写入 | `lld/02 §3.1` |
| 原子移动 | `lld/02 §3.2` |
| 列表（`count(*) over()`） | `lld/02 §3.3` |
| 审计写入/查询/导出 | `lld/03 §3.1–§3.3` |
| 采集游标 | `lld/03 §3.4` |
| 幂等台账 | `lld/05 §3.1` |
| 通知写入 | `lld/05 §3.2` |

## 5. 造数与性能验证

### 5.1 10 万行审计

```sql
insert into audit_event (id, occurred_at, actor, actor_type, action, target_type, target_id,
                         outcome, source, client_net, trace_id, detail)
select gen_random_uuid(),
       now() - (g || ' minutes')::interval,
       (array['zhangwei','liqiang','viewer01','wangfang'])[1 + (g % 4)],
       'USER',
       (array['LOGIN','LOGOUT','LOGIN_FAILED','ALERT_CLEARED','ACCESS_DENIED'])[1 + (g % 5)],
       (array['AUTH','ALERT','ENDPOINT'])[1 + (g % 3)],
       null,
       (array['SUCCESS','DENIED','FAILED'])[1 + (g % 3)],
       (array['APP','KEYCLOAK'])[1 + (g % 2)],
       '10.20.' || (g % 200) || '.0/24',
       'seed-' || g,
       '{"path":"/api/alerts/{id}/clear"}'::jsonb
from generate_series(1, 100000) g;
```

`gen_random_uuid()` 在 PG13+ 内置（无需扩展），符合「不使用扩展」约束。

度量：

```sql
explain (analyze, buffers)
select count(*) over () from audit_event
where occurred_at >= now() - interval '24 hours'
  and actor = 'zhangwei'
order by occurred_at desc limit 20;
```

记录实测值到 `docs/ai-log/T09.md`。

### 5.2 10 万行历史告警

```sql
insert into alerts_history (id, fingerprint, source, type, resource_id, event_code, severity,
    message, first_seen_at, last_seen_at, occurrence_count, latest_payload, latest_event_id,
    created_at, updated_at, cleared_at, cleared_by, cleared_reason, clear_mode)
select gen_random_uuid(), md5(g::text) || md5((g+1)::text), 'payment-api', '5xx',
       'res-' || g, '', 'HIGH', 'seed message ' || g || ' conn timeout',
       now() - interval '2 days', now() - interval '1 day', 3, '{}'::jsonb,
       gen_random_uuid(), now() - interval '2 days', now() - interval '1 day',
       now() - (g || ' minutes')::interval, 'seed', null, 'MANUAL'
from generate_series(1, 100000) g;
```

## 6. 迁移策略

- `V1__init.sql` 一次建全 7 张表 + 全部索引与约束；**不使用扩展**。
- Flyway 校验：`spring.flyway.validate-on-migrate=true`，`baseline-on-migrate=false`。
- 后续变更必须新版本文件（`V2__...`）+ ADR + 契约 §8 追加一行；**禁止改已发布迁移**。
- 约束命名统一：`pk_*` / `uq_*` / `ck_*` / `idx_*`，便于错误排查与后续 `drop constraint if exists`。

## 7. T01 落地校验清单

逐条在 T01 验收时执行：

| # | 校验 | 命令/断言 |
|---|---|---|
| 1 | 7 张表存在 | `\dt` 输出含 `alerts_active, alerts_history, alert_event, audit_event, processed_event, keycloak_cursor, notification` |
| 2 | 唯一索引存在 | `\d alerts_active` 含 `uq_alerts_active_fingerprint` |
| 3 | 部分唯一索引存在 | `\d audit_event` 含 `uq_audit_event_source_event` 且带 `WHERE` |
| 4 | 生成列生效 | 插入 `severity='CRITICAL'` 后 `severity_rank=4` |
| 5 | 约束生效 | 插入 `severity='WARN'` 报 `ck_alerts_active_severity` |
| 6 | 无扩展依赖 | `select extname from pg_extension` 只有 `plpgsql` |
| 7 | 时间列类型 | `\d alerts_active` 中 `first_seen_at` 为 `timestamptz` |
| 8 | 索引与契约一致 | 逐个核对 §3 表 |

## 8. 常见坑（写 SQL 前必读）

1. `partition` / `offset` 是保留字 → 用 `partition_no` / `record_offset`（契约 §2.5）。
2. `event_code` 不能存 NULL，否则唯一性对空值失效（契约 §2.1）。
3. `on conflict` 命中**部分唯一索引**时必须带谓词：`on conflict (source_event_id) where source_event_id is not null`。
4. 生成列不可在 `insert/update` 中赋值，只能读（含 `excluded.severity_rank`）。
5. `count(*) over ()` 与 `limit/offset` 同语句即可拿 total，不必二次 count。
6. 删除活动行后 `alert_event.alert_id` 仍有效（无 FK），不要加外键。
