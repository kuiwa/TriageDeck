# ADR-0012 新增 dashboard 告警严重度汇总接口

- 状态：已决策
- 日期：2026-12-04
- 影响：`docs/02b-contract.md §3`（新增 `#13` 路径）、`docs/api/openapi.yaml`（新增 path 与 schema）、`alert` 模块新增 controller/service/repo 层、前端 `useSeveritySummary` 改为单端点实现

## 背景

顶部活动告警看板（`SeverityDashboard`）需要按 CRITICAL/HIGH/MEDIUM/LOW/INFO 五个等级展示活动告警计数与总数。当前 `useSeveritySummary` 复用 `#1 GET /api/alerts/active`，按等级并发发 5 次请求，每次均走 `COUNT(*)` + 分页查询，数据库被查 5 次、网络来回 5 次，只为了返回 5 个整数，浪费较大。

## 决策

新增单一只读端点 `GET /api/alerts/severity-summary`，一次 SQL `GROUP BY severity` 返回五个等级的计数与总数，前端改为单端点轮询（保持 10 秒刷新、`placeholderData` 不闪烁）。

返回结构（`AlertSeveritySummaryView`）：

```json
{
  "counts": { "CRITICAL": 2, "HIGH": 5, "MEDIUM": 3, "LOW": 1, "INFO": 0 },
  "total": 11
}
```

- 权限：`alert:read`（与 `#1` 一致，viewer 可读）。
- 五个等级恒全部返回，缺省等级补 `0`，不因数据库无该等级行而缺字段。
- `total` 为各等级之和，与前端 `SeveritySummary.total` 语义一致。
- 不新增 DDL、不改已有字段、不改已有接口契约（#1…#12 保持不动）。
- 前端 `SeveritySummary` 接口形态（`counts: Record<Severity,number>` + `total`）保持不变，`SeverityDashboard` 与 `App.tsx` 无需改动。

## 理由

1. 一条聚合查询替代 5 次分页 + 5 次 `COUNT(*)`，数据库开销显著下降，尤其在告警量大时。
2. 端点职责单一（只做汇总，不分页、不排序、不返回明细），契约清晰，前端复用成本低。
3. 不改现有接口，避免对 `AlertTable`、`HistoryTable`、AI 查询等既有调用方造成任何影响。

## 后果

- 正：前端一次请求即得全部等级计数；后端单 SQL 完成；`SeverityDashboard` 行为与表现完全兼容。
- 负：新增一条需维护的路径与测试；契约文档与 `openapi.yaml`、`types.ts` 需同步更新（本期一次性补齐）。

## 替代方案

- 继续保留 5 次并发 `size=1` 查询：无需新契约，但请求与查询开销是新方案的 5 倍，拒绝。
- 在 `#1` 响应中额外带回 `counts`：改变现有返回结构，需改 `AlertPageView`/`AlertView` 与所有调用方，违反「不改已有契约」，拒绝。
