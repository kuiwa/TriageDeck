# AI 变更记录：投资助手一期（ADR-0143）

- 输入：`AGENTS.md`、`docs/00-index.md`、`docs/architecture-overview.md`、`docs/plan/retail-platform-v1.md`、`docs/lld/07-invest.md`、`docs/invest/contract-v1.md`、天气/零售模块实现。
- 返工：后端编译修复 3 次（Map.of 超 10 项、Rule ownerId、lambda 非 final）；前端 typecheck 修复 1 次（useMutation 参数）；`RuntimeConfigController` 保留旧构造器兼容既有测试；补充 SSE 重连与空响应解析修复。
- 人工改动：暂无；待真实环境验证视觉效果与 Keycloak/nginx 部署。

- 2026-12-29 上下文 v2：新增 V33 迁移、原始/前复权日 K 分离、10 年回补（腾讯翻页）、指标快照、估值、历史同步状态、多周期上下文、完整提示词/上下文快照、提示词预览、AI 投资约束；新增 IndicatorServiceTest、AdviceParserTest 多周期字段；前端提示词预览/同步历史按钮/多周期结论展示。
