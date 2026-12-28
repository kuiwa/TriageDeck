# 投资助手（A 股）一期实施计划

> 状态：实施中（ADR-0143）

## 1. 方案

- 后端新增 `:invest` 模块（仅依赖 platform/security），前端新增 `invest.kevivian.com` 独立子域入口。
- 行情：`QuoteCollector + QuoteProvider` 适配器（东财主、新浪/腾讯回退、Mock 测试）；实时缓存；日 K 落库历史，分时按需缓存。
- 持仓：流水 + 持仓同事务；移动加权成本；便捷调整/撤销/移除。
- LLM：规则触发 + 前端 AI 设置/提示词版本；结构化建议；自动评估 T+1/3/5/20；LLM 迭代复盘提案 → 人工确认应用/回滚 → 前后对比与复盘评论。
- 通知：站内 + SSE + 浏览器通知 + Webhook（加密脱敏、重试）。
- 准入：`invest-user`/`invest-admin` 角色，管理员创建用户，不开放注册。

## 2. 进度

| 项 | 状态 |
|---|---|
| ADR-0143 与契约/LLD | 已完成 |
| V30 迁移（14 张表） | 已完成 |
| 后端模块与接口 | 已完成（含港股搜索/行情/日K，已线上验证） |
| 前端子域与图表 | 已完成（需真机/浏览器验收视觉效果） |
| 部署/Keycloak/nginx/脚本 | 已完成（Keycloak 角色/客户端、SSL 证书、nginx invest 子域已就绪）；账号脚本支持自动读取 .env、grant-role/list |
| 测试与本地管线 | 已通过 local-pipeline-test、GitHub CI/CD，服务器部署与 invest 子域验证通过 |
