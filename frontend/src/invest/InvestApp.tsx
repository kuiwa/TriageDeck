import { useCallback, useEffect, useState } from "react";
import type { User } from "oidc-client-ts";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import {
  INVEST_CALLBACK_PATH,
  completeInvestSigninCallback,
  investUserManager,
  signinInvest,
  signoutInvest,
} from "./userManager";
import { investApi, investErrorMessage, streamNotifications } from "./api";
import { buildVersion } from "../auth/runtimeConfig";
import { OverviewPage } from "./pages/OverviewPage";
import { PortfolioPage } from "./pages/PortfolioPage";
import { MarketPage } from "./pages/MarketPage";
import { RulesAiPage } from "./pages/RulesAiPage";
import { AdvicePage } from "./pages/AdvicePage";
import { IterationPage } from "./pages/IterationPage";
import { AnalyticsPage } from "./pages/AnalyticsPage";
import { NotificationsPage } from "./pages/NotificationsPage";
import { AdminPage } from "./pages/AdminPage";
import { DISCLAIMER } from "./util";

export type TabKey =
  | "overview"
  | "portfolio"
  | "market"
  | "rules"
  | "advice"
  | "iterations"
  | "analytics"
  | "notifications"
  | "admin";

const TABS: { key: TabKey; label: string; icon: string }[] = [
  { key: "overview", label: "总览", icon: "◎" },
  { key: "portfolio", label: "持仓", icon: "▤" },
  { key: "market", label: "行情", icon: "◈" },
  { key: "rules", label: "规则与 AI", icon: "⚙" },
  { key: "advice", label: "建议复盘", icon: "✦" },
  { key: "iterations", label: "迭代闭环", icon: "↻" },
  { key: "analytics", label: "效果统计", icon: "▥" },
  { key: "notifications", label: "通知", icon: "◔" },
];

function isCallbackPath(): boolean {
  return window.location.pathname === INVEST_CALLBACK_PATH;
}

export function InvestApp() {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    const load = async () => {
      try {
        if (isCallbackPath()) {
          await completeInvestSigninCallback();
        }
        const current = await investUserManager.getUser();
        if (active) setUser(current);
      } catch (err) {
        if (active) setError(err instanceof Error ? err.message : "登录失败");
      } finally {
        if (active) setLoading(false);
      }
    };
    void load();
    const onLoaded = investUserManager.events.addUserLoaded((loaded) => setUser(loaded));
    const onUnloaded = investUserManager.events.addUserUnloaded(() => setUser(null));
    return () => {
      active = false;
      onLoaded();
      onUnloaded();
    };
  }, []);

  if (loading) {
    return <div className="inv-auth-shell"><div className="inv-loading">加载中…</div></div>;
  }
  if (!user) {
    return (
      <div className="inv-auth-shell">
        <div className="inv-auth-card">
          <div className="inv-logo">投</div>
          <h1>投资助手</h1>
          <p className="inv-muted">A 股行情 · 持仓盈亏 · AI 决策复盘迭代</p>
          {error && <p className="inv-error" role="alert">{error}</p>}
          <button type="button" className="inv-btn inv-btn-primary inv-btn-block" onClick={() => void signinInvest()}>
            登录
          </button>
          <p className="inv-auth-hint">账号由管理员创建，不开放自助注册。登录后需具备 invest 权限。</p>
          <p className="inv-build-version" title="与最新提交 SHA 对比可确认部署是否生效">版本 {buildVersion()}</p>
        </div>
      </div>
    );
  }
  return <InvestWorkspace user={user} />;
}

function InvestWorkspace({ user }: { user: User }) {
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<TabKey>("overview");
  const [symbol, setSymbol] = useState("sh000001");
  const [toast, setToast] = useState<{ title: string; body: string } | null>(null);

  const me = useQuery({ queryKey: ["invest", "me"], queryFn: () => investApi.me() });
  const notifications = useQuery({
    queryKey: ["invest", "notifications"],
    queryFn: () => investApi.notifications(),
    refetchInterval: 30000,
    enabled: me.data?.enabled === true,
  });

  const showToast = useCallback((title: string, body: string) => {
    setToast({ title, body });
    window.setTimeout(() => setToast(null), 8000);
  }, []);

  useEffect(() => {
    if (!me.data?.enabled) return;
    const controller = new AbortController();
    let stopped = false;
    let retryTimer = 0;
    const connect = async () => {
      try {
        await streamNotifications((payload) => {
          const record = payload as { title?: string; body?: string };
          const title = record.title ?? "投资助手通知";
          const body = record.body ?? "";
          showToast(title, body);
          if ("Notification" in window && Notification.permission === "granted") {
            new Notification(title, { body });
          }
          void queryClient.invalidateQueries({ queryKey: ["invest", "notifications"] });
        }, controller.signal);
      } catch {
        // 连接失败/超时后重连
      }
      if (!stopped) {
        retryTimer = window.setTimeout(() => void connect(), 5000);
      }
    };
    void connect();
    return () => {
      stopped = true;
      controller.abort();
      window.clearTimeout(retryTimer);
    };
  }, [me.data?.enabled, queryClient, showToast]);

  const canManageUsers = me.data?.permissions.some((p) => p.obj === "invest" && p.act === "manage_users") ?? false;
  const openSymbol = (next: string) => {
    setSymbol(next);
    setTab("market");
  };

  if (me.isLoading) {
    return <div className="inv-auth-shell"><div className="inv-loading">正在检查权限…</div></div>;
  }
  if (me.isError) {
    const message = investErrorMessage(me.error);
    const denied = message.includes("403") || message.toLowerCase().includes("denied")
      || message.includes("Permission") || message.includes("FORBIDDEN");
    return (
      <div className="inv-auth-shell">
        <div className="inv-auth-card">
          <div className="inv-logo inv-logo-warn">!</div>
          <h1>{denied ? "尚未开通投资助手" : "权限校验失败"}</h1>
          <p className="inv-muted">
            {denied
              ? "当前账号没有 invest 权限，请联系管理员在投资助手管理页开通账号。"
              : message}
          </p>
          <button type="button" className="inv-btn inv-btn-block" onClick={() => void signoutInvest()}>退出登录</button>
        </div>
      </div>
    );
  }
  if (!me.data?.enabled) {
    return (
      <div className="inv-auth-shell">
        <div className="inv-auth-card">
          <div className="inv-logo inv-logo-warn">!</div>
          <h1>尚未开通投资助手</h1>
          <p className="inv-muted">请联系管理员为你创建账号并授予 invest-user 角色。</p>
          <button type="button" className="inv-btn inv-btn-block" onClick={() => void signoutInvest()}>退出登录</button>
        </div>
      </div>
    );
  }

  const visibleTabs = canManageUsers ? [...TABS, { key: "admin" as TabKey, label: "用户管理", icon: "☰" }] : TABS;
  const unread = notifications.data?.unread ?? 0;

  return (
    <div className="inv-shell">
      <header className="inv-topbar">
        <div className="inv-brand">
          <span className="inv-logo inv-logo-sm">投</span>
          <div>
            <strong>投资助手</strong>
            <div className="inv-muted inv-small">{user.profile.preferred_username ?? user.profile.sub}</div>
          </div>
        </div>
        <div className="inv-disclaimer-chip" title={DISCLAIMER}>AI 辅助分析 · 不构成投资建议</div>
        <span className="inv-build-version" title="与最新提交 SHA 对比可确认部署是否生效">版本 {buildVersion()}</span>
        <button type="button" className="inv-btn inv-btn-ghost" onClick={() => void signoutInvest()}>退出</button>
      </header>

      <nav className="inv-tabs" aria-label="主导航">
        {visibleTabs.map((item) => (
          <button
            key={item.key}
            type="button"
            className={`inv-tab${tab === item.key ? " active" : ""}`}
            onClick={() => setTab(item.key)}
          >
            <span className="inv-tab-icon">{item.icon}</span>
            <span>{item.label}</span>
            {item.key === "notifications" && unread > 0 && <span className="inv-badge">{unread > 99 ? "99+" : unread}</span>}
          </button>
        ))}
      </nav>

      <main className="inv-main">
        {tab === "overview" && <OverviewPage onOpenSymbol={openSymbol} onNavigate={setTab} />}
        {tab === "portfolio" && <PortfolioPage onOpenSymbol={openSymbol} />}
        {tab === "market" && <MarketPage symbol={symbol} onSelectSymbol={setSymbol} />}
        {tab === "rules" && <RulesAiPage />}
        {tab === "advice" && <AdvicePage />}
        {tab === "iterations" && <IterationPage />}
        {tab === "analytics" && <AnalyticsPage />}
        {tab === "notifications" && <NotificationsPage />}
        {tab === "admin" && canManageUsers && <AdminPage />}
      </main>

      {toast && (
        <div className="inv-toast" role="status">
          <div className="inv-toast-title">{toast.title}</div>
          <div className="inv-toast-body">{toast.body}</div>
          <button type="button" className="inv-toast-close" onClick={() => setToast(null)}>×</button>
        </div>
      )}
    </div>
  );
}
