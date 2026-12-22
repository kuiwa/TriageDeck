/** 官网首页（kevivian.com）文案。key 前缀固定为 landing.，与 namespace 规则一致。 */
export const landing = {
  "landing.meta.title": "TriageDeck · 告警分诊台与统一审计",
  "landing.meta.description":
    "TriageDeck 把告警分诊、处置审计与 AI 辅助分析放进同一个控制台，每个动作都留痕。",

  "landing.nav.features": "核心能力",
  "landing.nav.stack": "技术栈",

  "landing.contact.button": "联系我",
  "landing.contact.title": "联系我",
  "landing.contact.hint": "扫码添加微信，备注 TriageDeck。",
  "landing.contact.qrAlt": "微信二维码",
  "landing.contact.close": "关闭",

  "landing.hero.eyebrow": "告警分诊 · 统一审计",
  "landing.hero.title": "把告警变成可追溯的处置流程",
  "landing.hero.description":
    "严重级别分诊、一键清除、全程审计、AI 辅助问答——一个控制台覆盖从告警涌入到处置留痕的完整链路。",
  "landing.hero.cta": "登录控制台",
  "landing.hero.ctaHint": "将跳转到 app.kevivian.com，使用 Keycloak 账号登录",
  "landing.hero.guestCta": "游客登录",
  "landing.hero.guestHint": "以只读访客身份进入控制台：可以查看告警、审计与 AI 问答，不能清除告警或修改任何配置。",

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

  "landing.feature.sources.title": "告警源可扩展",
  "landing.feature.sources.body":
    "天气只是当前接入的一个来源；同一套门限、分诊与审计模型可接入定时或实时数据源（如股票行情），告警门限由配置文件与运行时管理页维护。",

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
  "landing.stack.detail.preview": "实现示意",
  "landing.stack.detail.note": "片段取自本仓库实现，示意为纯 CSS/SVG。",

  "landing.stack.preview.virtualThreads": "虚拟线程调度",
  "landing.stack.preview.virtualThreads.caption":
    "每个请求跑在虚拟线程上，阻塞 I/O 时释放载体线程，吞吐不再受线程池大小限制。",
  "landing.stack.preview.requestRoute": "请求路由与健康检查",
  "landing.stack.preview.requestRoute.caption":
    "注解声明权限、Controller 只做转发，Actuator 暴露健康状态供编排探活。",
  "landing.stack.preview.jpaMapping": "实体与仓储映射",
  "landing.stack.preview.jpaMapping.caption":
    "实体只停留在 domain 层，查询通过 Repository 组合，不把表结构直接暴露给前端。",
  "landing.stack.preview.flyway": "迁移版本时间线",
  "landing.stack.preview.flyway.caption":
    "启动时校验并顺序执行迁移，数据库版本随代码一起可追溯。",
  "landing.stack.preview.postgres": "唯一索引与原子 UPSERT",
  "landing.stack.preview.postgres.caption":
    "用唯一索引加 ON CONFLICT 单语句合并告警，不做先查后插。",
  "landing.stack.preview.kafka": "分区与消费位点",
  "landing.stack.preview.kafka.caption":
    "当前每个 topic 单分区（partitions=1），按消息 key 保序消费；处理失败不提交位点并转入 *.dlt，需要并行时再调大分区数。",
  "landing.stack.preview.redis": "缓存命中与 TTL",
  "landing.stack.preview.redis.caption":
    "活动告警分页结果带 TTL 缓存，清除后按 generation 立即失效。",
  "landing.stack.preview.react": "组件树",
  "landing.stack.preview.react.caption":
    "按 feature 拆分组件，告警表与筛选器在活动、历史页复用。",
  "landing.stack.preview.typescript": "静态类型检查",
  "landing.stack.preview.typescript.caption":
    "开启 strict，接口类型由 OpenAPI 生成，禁止 any 与 @ts-ignore。",
  "landing.stack.preview.vite": "双入口构建产物",
  "landing.stack.preview.vite.caption":
    "一次构建产出控制台与官网两个入口，静态资源随 jar 一起发布。",
  "landing.stack.preview.query": "查询缓存生命周期",
  "landing.stack.preview.query.caption":
    "TanStack Query 管理缓存与轮询，搜索过滤直接在前端数据上完成。",
  "landing.stack.preview.oidc": "OIDC + PKCE 时序",
  "landing.stack.preview.oidc.caption":
    "授权码加 PKCE 换取 token，access token 只放内存并自动静默续期。",
  "landing.stack.preview.casbin": "策略矩阵",
  "landing.stack.preview.casbin.caption":
    "角色到接口动作逐条判定，拒绝的请求同样写入审计。",
  "landing.stack.preview.compose": "容器编排与健康",
  "landing.stack.preview.compose.caption":
    "Compose 编排五个容器，healthcheck 决定启动顺序。",
  "landing.stack.preview.actions": "CI 阶段",
  "landing.stack.preview.actions.caption":
    "每次提交先跑后端测试与前端构建，再产出镜像。",
  "landing.stack.preview.nginx": "反向代理与 TLS",
  "landing.stack.preview.nginx.caption":
    "nginx 终止 TLS 并按路径分流，Let's Encrypt 自动续证。",
  "landing.stack.preview.generic": "通用接入",
  "landing.stack.preview.generic.caption":
    "构建、运行与配置三段式接入，具体细节以代码片段为准。",
  "landing.footer.privacy": "隐私政策",
  "landing.footer.terms": "用户协议",
  "landing.footer.minor": "未成年人保护规则",
  "landing.footer.note": "TriageDeck 内部系统，仅授权账号可用。",
  "landing.footer.visits": "访问次数：{total}（今日 {today}）",
  "landing.footer.icp": "蜀ICP备2026078742号-1",
  "landing.footer.rights": "© {year} TriageDeck",
} as const;
