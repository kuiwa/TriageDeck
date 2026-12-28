import { investUserManager } from "./userManager";
import { ApiRequestError } from "../shared/api/apiError";
import { getCurrentLocale } from "../shared/i18n/locales";

export interface PermissionView {
  obj: string;
  act: string;
}

export interface MeView {
  userId: string;
  username: string;
  roles: string[];
  enabled: boolean;
  permissions: PermissionView[];
}

export interface InstrumentView {
  symbol: string;
  name: string;
  type: string;
  exchange: string;
}

export interface QuoteView {
  symbol: string;
  name: string;
  type: string;
  price: number;
  prevClose: number;
  open: number;
  high: number;
  low: number;
  change: number;
  changePct: number;
  volume: number;
  amount: number;
  quoteTime: string;
  source: string;
  stale: boolean;
}

export interface BarView {
  time: string;
  open: number;
  high: number;
  low: number;
  close: number;
  volume: number;
  amount: number;
  changePct: number | null;
}

export interface HistoryView {
  symbol: string;
  period: string;
  sourceDate: string | null;
  bars: BarView[];
}

export interface WatchItemView {
  id: string;
  symbol: string;
  name: string;
  type: string;
  sortOrder: number;
  quote: QuoteView | null;
}

export interface TradeView {
  id: string;
  symbol: string;
  side: string;
  quantity: number;
  price: number;
  fee: number;
  tradedAt: string;
  note: string;
  reversesTradeId: string | null;
  quantityBefore: number | null;
  quantityAfter: number | null;
  createdAt: string;
  reversed: boolean;
}

export interface HoldingView {
  symbol: string;
  name: string;
  quantity: number;
  avgCost: number;
  price: number;
  marketValue: number;
  costValue: number;
  pnl: number;
  pnlPct: number;
  dayPnl: number;
  realizedPnl: number;
  weightPct: number;
  source: string;
  stale: boolean;
}

export interface PortfolioView {
  totalMarketValue: number;
  totalCostValue: number;
  totalPnl: number;
  totalPnlPct: number;
  dayPnl: number;
  realizedPnl: number;
  positions: HoldingView[];
}

export interface RuleView {
  id: string;
  symbol: string;
  ruleType: string;
  threshold: number;
  enabled: boolean;
  cooldownSeconds: number;
  aiEnabled: boolean;
  lastTriggeredAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface AiSettingView {
  enabled: boolean;
  triggerOnRule: boolean;
  autoIterationReview: boolean;
  dailySummaryEnabled: boolean;
  dailySummaryTime: string;
  cooldownSeconds: number;
  notifyEnabled: boolean;
  modelId: string;
  activePromptVersionId: string | null;
  activePromptName: string;
  investmentHorizon: string;
  riskTolerance: string;
  maxSingleWeightPct: number;
  maxDrawdownPct: number;
  historyYears: number;
}

export interface PromptVersionView {
  id: string;
  versionNo: number;
  name: string;
  systemPrompt: string;
  userTemplate: string;
  note: string;
  createdAt: string;
  active: boolean;
}

export interface EvalView {
  horizonDays: number;
  evalDate: string;
  endPrice: number;
  returnPct: number;
  maxRunupPct: number;
  maxDrawdownPct: number;
  correct: boolean;
}

export interface AdviceView {
  id: string;
  symbol: string;
  triggerType: string;
  triggerRuleId: string | null;
  triggerPrice: number;
  quoteSnapshot: string;
  ruleSnapshot: string;
  promptVersionId: string | null;
  promptVersionName: string;
  systemPrompt: string;
  userTemplate: string;
  systemPromptSnapshot: string;
  userPromptSnapshot: string;
  contextSnapshot: string;
  dataQuality: string;
  longTermView: string;
  midTermView: string;
  shortTermView: string;
  iterationId: string | null;
  action: string;
  confidence: number;
  summary: string;
  reasons: string[];
  risks: string[];
  model: string;
  evalStatus: string;
  humanLabel: string | null;
  feedbackNote: string | null;
  createdAt: string;
  evals: EvalView[];
  pending: boolean;
}

export interface AnalyticsGroupView {
  key: string;
  sampleCount: number;
  correctCount: number;
  winRatePct: number;
  avgReturnPct: number;
  avgMaxDrawdownPct: number;
}

export interface AnalyticsView {
  groupBy: string;
  horizonDays: number;
  totalSamples: number;
  overallWinRatePct: number;
  overallAvgReturnPct: number;
  groups: AnalyticsGroupView[];
}

export interface ProposalView {
  id: string;
  changeType: string;
  targetId: string | null;
  currentValue: string;
  proposedValue: string;
  rationale: string;
  expectedEffect: string;
  risk: string;
  confidence: number;
  status: string;
  decidedAt: string | null;
  appliedAt: string | null;
  appliedRef: string;
  createdAt: string;
}

export interface IterationView {
  id: string;
  title: string;
  scopeFrom: string;
  scopeTo: string;
  triggerType: string;
  status: string;
  sampleCount: number;
  note: string;
  metricsBaseline: string;
  metricsFollowup: string;
  llmDiagnosis: string;
  llmRetro: string;
  appliedAt: string | null;
  followupDueAt: string | null;
  createdAt: string;
  proposals: ProposalView[];
  samples: AdviceView[];
  baselineByAction: AnalyticsGroupView[];
  baselineByPrompt: AnalyticsGroupView[];
}

export interface NotificationView {
  id: string;
  adviceId: string | null;
  channel: string;
  title: string;
  body: string;
  status: string;
  readAt: string | null;
  retryCount: number;
  lastError: string | null;
  createdAt: string;
}

export interface NotificationListView {
  unread: number;
  items: NotificationView[];
}

export interface NotifyChannelView {
  id: string;
  channelType: string;
  name: string;
  endpointMasked: string;
  hasSecret: boolean;
  enabled: boolean;
  createdAt: string;
}

export interface AdminUserView {
  id: string;
  username: string;
  email: string;
  displayName: string;
  enabled: boolean;
  realmRoles: string[];
}

export interface AdminCreateUserView {
  user: AdminUserView;
  temporaryPassword: string;
}

export interface AdminResetPasswordView {
  temporaryPassword: string;
}

export interface PromptPreviewView {
  promptVersionName: string;
  systemPrompt: string;
  userPrompt: string;
  context: string;
  dataQuality: string;
}

export interface HistorySyncView {
  symbol: string;
  status: string;
  years: number;
  qfqBars: number;
  rawBars: number;
  earliestDate: string | null;
  latestDate: string | null;
  lastError: string | null;
  requestedAt: string;
  startedAt: string | null;
  finishedAt: string | null;
}

export interface SnapshotView {
  symbol: string;
  tradeDate: string | null;
  benchmarkSymbol: string;
  metrics: string;
  valuationDate: string | null;
  peTtm: number | null;
  pb: number | null;
  dividendYield: number | null;
  pePct5y: number | null;
  pbPct5y: number | null;
}

export interface WebhookTestView {
  ok: boolean;
  message: string;
}

export function investErrorMessage(error: unknown): string {
  if (error instanceof ApiRequestError) {
    return error.serverMessage?.trim() || error.message;
  }
  if (error instanceof Error) return error.message;
  return String(error);
}

let inflightRenewal: Promise<string | null> | null = null;

function renew(): Promise<string | null> {
  inflightRenewal ??= investUserManager
    .signinSilent()
    .then((user) => user?.access_token ?? null)
    .catch(() => null)
    .finally(() => {
      inflightRenewal = null;
    });
  return inflightRenewal;
}

async function accessToken(): Promise<string> {
  const user = await investUserManager.getUser();
  if (user?.access_token && (!user.expires_at || user.expires_at - Date.now() / 1000 > 30)) {
    return user.access_token;
  }
  const renewed = await renew();
  if (!renewed) {
    throw new ApiRequestError("UNAUTHORIZED");
  }
  return renewed;
}

export async function investFetch(path: string, init: RequestInit = {}, retry = true): Promise<Response> {
  const token = await accessToken();
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${token}`);
  headers.set("Accept-Language", getCurrentLocale() === "zh" ? "zh-CN" : "en");
  const response = await fetch(path, { ...init, headers });
  if (response.status === 401 && retry) {
    const renewed = await renew();
    if (renewed) {
      const retryHeaders = new Headers(init.headers);
      retryHeaders.set("Authorization", `Bearer ${renewed}`);
      retryHeaders.set("Accept-Language", getCurrentLocale() === "zh" ? "zh-CN" : "en");
      return fetch(path, { ...init, headers: retryHeaders });
    }
  }
  return response;
}

async function json<T>(response: Response, fallbackCode: string): Promise<T> {
  if (!response.ok) {
    let code = fallbackCode;
    let message = "";
    try {
      const body = (await response.json()) as { code?: string; message?: string };
      code = body.code || fallbackCode;
      message = body.message || "";
    } catch {
      // 非 JSON 错误响应
    }
    throw new ApiRequestError(code, message);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  const text = await response.text();
  if (!text.trim()) {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}

function postInit(body?: unknown, method = "POST"): RequestInit {
  return {
    method,
    headers: { "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  };
}

export const investApi = {
  me: () => investFetch("/api/invest/me").then((r) => json<MeView>(r, "ME_FAILED")),
  searchInstruments: (keyword: string) =>
    investFetch(`/api/invest/instruments/search?keyword=${encodeURIComponent(keyword)}`)
      .then((r) => json<InstrumentView[]>(r, "SEARCH_FAILED")),
  quotes: (symbols: string[]) =>
    investFetch(`/api/invest/quotes?symbols=${encodeURIComponent(symbols.join(","))}`)
      .then((r) => json<QuoteView[]>(r, "QUOTES_FAILED")),
  history: (symbol: string, period: string, from?: string, to?: string) => {
    const params = new URLSearchParams({ symbol, period });
    if (from) params.set("from", from);
    if (to) params.set("to", to);
    return investFetch(`/api/invest/history?${params.toString()}`)
      .then((r) => json<HistoryView>(r, "HISTORY_FAILED"));
  },
  watchlist: () => investFetch("/api/invest/watchlist").then((r) => json<WatchItemView[]>(r, "WATCHLIST_FAILED")),
  addWatch: (symbol: string, name?: string, type?: string) =>
    investFetch("/api/invest/watchlist", postInit({ symbol, name, type }))
      .then((r) => json<WatchItemView>(r, "WATCH_ADD_FAILED")),
  deleteWatch: (id: string) =>
    investFetch(`/api/invest/watchlist/${id}`, postInit(undefined, "DELETE"))
      .then((r) => json<void>(r, "WATCH_DELETE_FAILED")),
  portfolio: () => investFetch("/api/invest/portfolio").then((r) => json<PortfolioView>(r, "PORTFOLIO_FAILED")),
  trades: (symbol?: string) => {
    const q = symbol ? `?symbol=${encodeURIComponent(symbol)}&limit=200` : "?limit=200";
    return investFetch(`/api/invest/trades${q}`).then((r) => json<TradeView[]>(r, "TRADES_FAILED"));
  },
  addTrade: (body: { symbol: string; side: string; quantity: number; price: number; fee: number; tradedAt?: string; note?: string }) =>
    investFetch("/api/invest/trades", postInit(body)).then((r) => json<TradeView>(r, "TRADE_FAILED")),
  reverseTrade: (id: string) =>
    investFetch(`/api/invest/trades/${id}/reverse`, postInit()).then((r) => json<TradeView>(r, "REVERSE_FAILED")),
  adjustPosition: (body: { symbol: string; targetQuantity: number; price?: number; note?: string }) =>
    investFetch("/api/invest/positions/adjust", postInit(body)).then((r) => json<TradeView>(r, "ADJUST_FAILED")),
  addDividend: (body: { symbol: string; amount: number; tradedAt?: string; note?: string }) =>
    investFetch("/api/invest/positions/dividend", postInit(body)).then((r) => json<TradeView>(r, "DIVIDEND_FAILED")),
  removePosition: (symbol: string) =>
    investFetch(`/api/invest/positions/${encodeURIComponent(symbol)}`, postInit(undefined, "DELETE"))
      .then((r) => json<void>(r, "REMOVE_FAILED")),
  rules: () => investFetch("/api/invest/rules").then((r) => json<RuleView[]>(r, "RULES_FAILED")),
  createRule: (body: { symbol: string; ruleType: string; threshold: number; enabled?: boolean; cooldownSeconds?: number; aiEnabled?: boolean }) =>
    investFetch("/api/invest/rules", postInit(body)).then((r) => json<RuleView>(r, "RULE_CREATE_FAILED")),
  updateRule: (id: string, body: { symbol: string; ruleType: string; threshold: number; enabled?: boolean; cooldownSeconds?: number; aiEnabled?: boolean }) =>
    investFetch(`/api/invest/rules/${id}`, postInit(body, "PATCH")).then((r) => json<RuleView>(r, "RULE_UPDATE_FAILED")),
  deleteRule: (id: string) =>
    investFetch(`/api/invest/rules/${id}`, postInit(undefined, "DELETE")).then((r) => json<void>(r, "RULE_DELETE_FAILED")),
  aiSetting: () => investFetch("/api/invest/ai-setting").then((r) => json<AiSettingView>(r, "SETTING_FAILED")),
  updateAiSetting: (body: Partial<Omit<AiSettingView, "activePromptVersionId" | "activePromptName">>) =>
    investFetch("/api/invest/ai-setting", postInit(body, "PUT")).then((r) => json<AiSettingView>(r, "SETTING_UPDATE_FAILED")),
  prompts: () => investFetch("/api/invest/prompt-versions").then((r) => json<PromptVersionView[]>(r, "PROMPTS_FAILED")),
  createPrompt: (body: { name: string; systemPrompt: string; userTemplate: string; note: string }) =>
    investFetch("/api/invest/prompt-versions", postInit(body)).then((r) => json<PromptVersionView>(r, "PROMPT_CREATE_FAILED")),
  updatePrompt: (id: string, body: { name: string; systemPrompt: string; userTemplate: string; note: string }) =>
    investFetch(`/api/invest/prompt-versions/${id}`, postInit(body, "PATCH")).then((r) => json<PromptVersionView>(r, "PROMPT_UPDATE_FAILED")),
  deletePrompt: (id: string) =>
    investFetch(`/api/invest/prompt-versions/${id}`, postInit(undefined, "DELETE")).then((r) => json<void>(r, "PROMPT_DELETE_FAILED")),
  activatePrompt: (id: string) =>
    investFetch(`/api/invest/prompt-versions/${id}/activate`, postInit()).then((r) => json<PromptVersionView>(r, "PROMPT_ACTIVATE_FAILED")),
  previewPrompt: (body: { symbol: string; promptVersionId?: string | null; systemPrompt?: string; userTemplate?: string }) =>
    investFetch("/api/invest/prompt-versions/preview", postInit(body)).then((r) => json<PromptPreviewView>(r, "PROMPT_PREVIEW_FAILED")),
  syncHistory: (symbol: string) =>
    investFetch(`/api/invest/instruments/${encodeURIComponent(symbol)}/sync-history`, postInit())
      .then((r) => json<HistorySyncView>(r, "SYNC_HISTORY_FAILED")),
  syncStatus: (symbol: string) =>
    investFetch(`/api/invest/instruments/${encodeURIComponent(symbol)}/sync-status`)
      .then((r) => json<HistorySyncView | null>(r, "SYNC_STATUS_FAILED")),
  snapshot: (symbol: string) =>
    investFetch(`/api/invest/instruments/${encodeURIComponent(symbol)}/snapshot`)
      .then((r) => json<SnapshotView>(r, "SNAPSHOT_FAILED")),
  advice: (symbol?: string) => {
    const q = symbol ? `?symbol=${encodeURIComponent(symbol)}&limit=100` : "?limit=100";
    return investFetch(`/api/invest/advice${q}`).then((r) => json<AdviceView[]>(r, "ADVICE_FAILED"));
  },
  analyze: (symbol: string, note?: string) =>
    investFetch("/api/invest/advice/analyze", postInit({ symbol, note })).then((r) => json<AdviceView>(r, "ANALYZE_FAILED")),
  feedback: (id: string, label: string, note: string) =>
    investFetch(`/api/invest/advice/${id}/feedback`, postInit({ label, note })).then((r) => json<AdviceView>(r, "FEEDBACK_FAILED")),
  evaluateNow: () => investFetch("/api/invest/advice/evaluate", postInit()).then((r) => json<number>(r, "EVAL_FAILED")),
  analytics: (groupBy: string, from?: string, to?: string) => {
    const params = new URLSearchParams({ groupBy });
    if (from) params.set("from", from);
    if (to) params.set("to", to);
    return investFetch(`/api/invest/analytics/advice-performance?${params.toString()}`)
      .then((r) => json<AnalyticsView>(r, "ANALYTICS_FAILED"));
  },
  iterations: () => investFetch("/api/invest/iterations").then((r) => json<IterationView[]>(r, "ITERATIONS_FAILED")),
  iteration: (id: string) => investFetch(`/api/invest/iterations/${id}`).then((r) => json<IterationView>(r, "ITERATION_FAILED")),
  createIteration: (body: { from?: string; to?: string; note?: string }) =>
    investFetch("/api/invest/iterations", postInit(body)).then((r) => json<IterationView>(r, "ITERATION_CREATE_FAILED")),
  decideProposal: (iterationId: string, proposalId: string, status: string, proposedValue?: unknown) =>
    investFetch(`/api/invest/iterations/${iterationId}/proposals/${proposalId}/decide`,
      postInit({ status, proposedValue })).then((r) => json<IterationView>(r, "DECIDE_FAILED")),
  applyIteration: (id: string) =>
    investFetch(`/api/invest/iterations/${id}/apply`, postInit()).then((r) => json<IterationView>(r, "APPLY_FAILED")),
  rollbackIteration: (id: string) =>
    investFetch(`/api/invest/iterations/${id}/rollback`, postInit()).then((r) => json<IterationView>(r, "ROLLBACK_FAILED")),
  retroIteration: (id: string) =>
    investFetch(`/api/invest/iterations/${id}/retro`, postInit()).then((r) => json<IterationView>(r, "RETRO_FAILED")),
  notifications: () => investFetch("/api/invest/notifications").then((r) => json<NotificationListView>(r, "NOTIFICATIONS_FAILED")),
  markRead: (id: string) =>
    investFetch(`/api/invest/notifications/${id}/read`, postInit()).then((r) => json<void>(r, "READ_FAILED")),
  markAllRead: () =>
    investFetch("/api/invest/notifications/read-all", postInit()).then((r) => json<number>(r, "READ_ALL_FAILED")),
  channels: () => investFetch("/api/invest/notify-channels").then((r) => json<NotifyChannelView[]>(r, "CHANNELS_FAILED")),
  createChannel: (body: { channelType: string; name: string; endpoint: string; secret?: string; enabled?: boolean }) =>
    investFetch("/api/invest/notify-channels", postInit(body)).then((r) => json<NotifyChannelView>(r, "CHANNEL_CREATE_FAILED")),
  updateChannel: (id: string, body: { name?: string; endpoint?: string; secret?: string; enabled?: boolean }) =>
    investFetch(`/api/invest/notify-channels/${id}`, postInit(body, "PATCH")).then((r) => json<NotifyChannelView>(r, "CHANNEL_UPDATE_FAILED")),
  deleteChannel: (id: string) =>
    investFetch(`/api/invest/notify-channels/${id}`, postInit(undefined, "DELETE")).then((r) => json<void>(r, "CHANNEL_DELETE_FAILED")),
  testChannel: (id: string) =>
    investFetch(`/api/invest/notify-channels/${id}/test`, postInit()).then((r) => json<WebhookTestView>(r, "CHANNEL_TEST_FAILED")),
  adminUsers: () => investFetch("/api/invest/admin/users").then((r) => json<AdminUserView[]>(r, "ADMIN_USERS_FAILED")),
  adminCreateUser: (body: { username: string; email?: string; displayName?: string }) =>
    investFetch("/api/invest/admin/users", postInit(body)).then((r) => json<AdminCreateUserView>(r, "ADMIN_CREATE_FAILED")),
  adminDisableUser: (id: string) =>
    investFetch(`/api/invest/admin/users/${id}/disable`, postInit()).then((r) => json<void>(r, "ADMIN_DISABLE_FAILED")),
  adminResetPassword: (id: string) =>
    investFetch(`/api/invest/admin/users/${id}/reset-password`, postInit()).then((r) => json<AdminResetPasswordView>(r, "ADMIN_RESET_FAILED")),
};

/** 以 fetch 流方式读取 SSE（Authorization 头鉴权，不把 token 放 URL/localStorage）。 */
export async function streamNotifications(
  onEvent: (payload: unknown) => void,
  signal: AbortSignal,
): Promise<void> {
  const response = await investFetch("/api/invest/notifications/stream", {
    headers: { Accept: "text/event-stream" },
    signal,
  });
  if (!response.ok || !response.body) {
    throw new ApiRequestError("SSE_FAILED");
  }
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    let index = buffer.indexOf("\n\n");
    while (index >= 0) {
      const chunk = buffer.slice(0, index);
      buffer = buffer.slice(index + 2);
      let event = "message";
      const dataLines: string[] = [];
      for (const line of chunk.split("\n")) {
        if (line.startsWith("event:")) event = line.slice(6).trim();
        if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
      }
      if (event === "notification" && dataLines.length > 0) {
        try {
          onEvent(JSON.parse(dataLines.join("\n")) as unknown);
        } catch {
          // 忽略非法 SSE 载荷
        }
      }
      index = buffer.indexOf("\n\n");
    }
  }
}
