# RETAIL-1 零售平台 R0–R7 实施记录

- 输入：`.local/MinerU_markdown_家具全渠道销售及库存协同平台功能方案_…md`、`docs/plan/retail-platform-v1.md`、`AGENTS.md`、`docs/02b-contract.md` 风格约定。
- 一次通过 / 返工：R0/R1 基本一次通过；R2 后补 `find*` 查询与 `@Auditable` 枚举 + V29；R3–R7 单元测试有 4 处返工（Mockito 调用次数、订单行分配 mock、买家名脱敏长度、ObjectMapper 模块）。
- 人工改动：DDL 草案确认（用户确认）、授权服务器执行证书与 Keycloak 同步、合并与部署授权。
- 提交：R0/R1 `ea8f2bd`；R2 `54d9a22`；R3–R7 `4346609`。
