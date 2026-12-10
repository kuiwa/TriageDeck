/** 控制台外壳：顶栏、Tab、总览、认证状态、会话卡片与 mock 提示。 */
export const console = {
  "console.meta.title": "TriageDeck · 告警分诊台",
  "console.nav.aria": "主导航",
  "console.brand.description": "告警分诊台 · 统一审计控制台",
  "console.account.fallbackUser": "用户",
  "console.account.fallbackRole": "查看者",
  "console.account.profile": "Profile",
  "console.account.password": "Password",
  "console.account.admin": "Keycloak Admin console",

  "console.tabs.aria": "告警标签页",
  "console.tabs.active": "活动告警",
  "console.tabs.history": "历史告警",
  "console.tabs.audit": "审计时间线",
  "console.tabs.ai": "AI 查询",
  "console.tabs.ingest": "告警上报",
  "console.tabs.weather": "天气管理",
  "console.tabs.guestbook": "留言板",

  "console.eyebrow.alerts": "Alert operations",
  "console.eyebrow.live": "Live overview",
  "console.eyebrow.weather": "Weather management",

  "console.overview.title": "告警总览",
  "console.overview.description": "集中查看并跟进当前处于活动状态的告警。",
  "console.overview.mockTitle": "告警总览（模拟数据）",
  "console.overview.mockDescription": "本数据为静态模拟数据，用于演示与静态展示，不接任何后端服务。",

  "console.clear.alreadyCleared": "该告警已被其他用户清除",
  "console.clear.cleared": "告警已清除",
  "console.clear.mockDisabled": "模拟模式下不可执行清除操作",

  "console.detail.loadFailed": "加载详情失败：{message}",

  "console.session.title": "当前会话",
  "console.session.caption": "已验证的身份与授权信息",
  "console.session.mockCaption": "模拟演示身份（未接 Keycloak）",
  "console.session.username": "用户名",
  "console.session.roles": "角色",
  "console.session.permissions": "权限",

  "console.auth.failedTitle": "登录失败",
  "console.auth.failedDescription": "无法完成身份验证，请重新登录。",
  "console.auth.retry": "重新登录",
  "console.auth.connectingTitle": "正在连接 TriageDeck",
  "console.auth.connectingDescription": "正在验证身份并加载告警工作台…",
  "console.auth.whoamiFailedTitle": "身份校验失败",
  "console.auth.whoamiFailedDescription": "请刷新页面或重新登录后重试。",

  "console.severity.title": "活动告警实时分布",
  "console.severity.caption.total": "共 {total} 条活动告警 · 每 10 秒自动刷新",
  "console.severity.caption.unavailable": "计数暂不可用，稍后自动重试",
  "console.severity.caption.loading": "正在加载活动告警数量…",
  "console.severity.live": "实时",
} as const;
