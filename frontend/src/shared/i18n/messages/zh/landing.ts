/** 官网首页（kevivian.com）文案。key 前缀固定为 landing.，与 namespace 规则一致。 */
export const landing = {
  "landing.meta.title": "TriageDeck · 告警分诊台与统一审计",
  "landing.meta.description":
    "TriageDeck 把告警分诊、处置审计与 AI 辅助分析放进同一个控制台，每个动作都留痕。",

  "landing.nav.features": "核心能力",
  "landing.nav.stack": "技术栈",

  "landing.hero.eyebrow": "告警分诊 · 统一审计",
  "landing.hero.title": "把告警变成可追溯的处置流程",
  "landing.hero.description":
    "严重级别分诊、一键清除、全程审计、AI 辅助问答——一个控制台覆盖从告警涌入到处置留痕的完整链路。",
  "landing.hero.cta": "登录控制台",
  "landing.hero.ctaHint": "将跳转到 app.kevivian.com，使用 Keycloak 账号登录",

  "landing.features.title": "核心能力",
  "landing.features.description": "围绕「分诊 → 处置 → 追溯」设计，每个动作都会留下审计记录。",

  "landing.feature.triage.title": "告警分诊",
  "landing.feature.triage.body":
    "从 CRITICAL 到 INFO 五级分诊，可按级别、来源、时间过滤；活动告警自动轮询刷新。",

  "landing.feature.audit.title": "统一审计",
  "landing.feature.audit.body":
    "登录、查询、清除、权限拒绝全部落库，可按操作者、动作、结果检索。",

  "landing.feature.ai.title": "AI 辅助",
  "landing.feature.ai.body":
    "用自然语言询问当前告警并生成处置摘要；AI 只读，不能修改任何告警状态。",

  "landing.feature.weather.title": "天气告警源",
  "landing.feature.weather.body":
    "把气象观测接入同一套告警模型，按城市门限自动生成、到期自动清除。",

  "landing.feature.ingress.title": "多路摄入",
  "landing.feature.ingress.body":
    "Kafka 与 Redis 双通道摄入，失败消息进死信队列，入口模式由环境变量切换。",

  "landing.feature.access.title": "细粒度授权",
  "landing.feature.access.body":
    "Keycloak OIDC + PKCE 登录，Casbin 按角色控制到接口动作级别。",

  "landing.stack.title": "技术栈",
  "landing.stack.description":
    "模块化单体：一个 jar 内含前端静态资源，Docker Compose 编排全部依赖。",
  "landing.stack.backend": "后端",
  "landing.stack.messaging": "消息与缓存",
  "landing.stack.frontend": "前端",
  "landing.stack.security": "认证与授权",
  "landing.stack.ops": "交付",

  "landing.stack.chipHint": "点击查看代码与界面预览",
  "landing.stack.detail.dialogAria": "{name} 的实现预览",
  "landing.stack.detail.close": "关闭",
  "landing.stack.detail.code": "代码片段",
  "landing.stack.detail.preview": "界面预览",
  "landing.stack.detail.note": "片段取自本仓库实现，预览为纯 CSS/SVG 示意。",
  "landing.stack.detail.previewAlerts": "告警列表",
  "landing.stack.detail.previewWeather": "门限色带与温度曲线",
  "landing.stack.detail.previewFlow": "告警处理链路",
  "landing.stack.detail.previewSeverity": "级别",
  "landing.stack.detail.previewSource": "来源",
  "landing.stack.detail.previewLastSeen": "最近发生",
  "landing.stack.detail.previewIngest": "Kafka 摄入",
  "landing.stack.detail.previewRule": "门限评估",
  "landing.stack.detail.previewAlert": "告警合并",
  "landing.stack.detail.previewAudit": "审计留痕",
  "landing.footer.note": "TriageDeck 内部系统，仅授权账号可用。",
  "landing.footer.rights": "© {year} TriageDeck",
} as const;
