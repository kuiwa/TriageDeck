import { useCallback, useEffect, useRef, useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { signinWithLocale, userManager } from "./auth/userManager";
import { signInAsGuestIfRequested, clearGuestSession } from "./auth/guestLogin";
import { onAccessTokenChanged, onSilentRenewError } from "./auth/accessToken";
import {
  KEYCLOAK_ACCOUNT_PASSWORD_URL,
  KEYCLOAK_ACCOUNT_PROFILE_URL,
  KEYCLOAK_ADMIN_CONSOLE_URL,
} from "./auth/keycloakUrls";
import { getWhoami, type WhoAmI } from "./shared/api/apiClient";
import type { User } from "oidc-client-ts";
import type { AlertsQueryParams } from "./features/alerts/hooks/useAlerts";
import { MOCK_WHOAMI } from "./shared/mockData";
import { AlertTable } from "./features/alerts/components/AlertTable";
import { HistoryTable } from "./features/alerts/components/HistoryTable";
import { AlertDetailPanel } from "./features/alerts/components/AlertDetailPanel";
import { Topbar } from "./features/alerts/components/Topbar";
import { WeatherPage } from "./features/alerts/components/WeatherPage";
import { GuestbookPanel } from "./features/guestbook/components/GuestbookPanel";
import { AuditTable } from "./features/audit/components/AuditTable";
import { AiQueryPanel } from "./features/ai/components/AiQueryPanel";
import { IngestForm } from "./features/alerts/components/IngestForm";
import { SeverityDashboard } from "./features/alerts/components/SeverityDashboard";
import {
  clearAlert,
  usePageClamp,
  useAlertDetail,
} from "./features/alerts/hooks/useAlerts";
import {
  useActiveAlertDataset,
  useHistoryAlertDataset,
} from "./features/alerts/hooks/useAlertDataset";
import { useSeveritySummary } from "./features/alerts/hooks/useSeveritySummary";
import { useMockAlerts, useMockHistoryAlerts } from "./features/alerts/hooks/useMockAlerts";
import { useI18n } from "./shared/i18n";
import { describeApiError } from "./shared/i18n/errors";

let authenticationInitialization: Promise<User | null> | undefined;

/**
 * 同一页面生命周期内只发起一次登录跳转。
 * 没有这层保护时，StrictMode 双次渲染、告警/身份接口同时 401 都会各自调用
 * signinRedirect()，后一次跳转会取消前一次的 /auth 请求（DevTools 里 status 为空），
 * 页面表现为「不停刷新」。
 */
let loginRedirectStarted = false;

function redirectToLogin(force = false): Promise<void> {
  if (!force && loginRedirectStarted) return Promise.resolve();
  loginRedirectStarted = true;
  return (async () => {
    // 上一次登录失败会残留 signin state（sessionStorage），不清掉时重试会直接抛错，
    // 被调用方吞掉后表现为「点重新登录毫无反应」。
    await userManager.clearStaleState();
    await signinWithLocale();
  })().catch((error: unknown) => {
    loginRedirectStarted = false;
    throw error;
  });
}

function initializeAuthentication(): Promise<User | null> {
  authenticationInitialization ??= (async () => {
    if (window.location.pathname === "/callback") {
      await userManager.signinRedirectCallback();
      clearGuestSession();
      window.history.replaceState({}, "", "/");
    }
    // 官网「游客登录」：?guest=1 或本会话已是游客时直接做只读登录；
    // 失败（后端关闭/凭据失效）则退回正常 OIDC 登录，不阻塞入口。
    const guestUser = await signInAsGuestIfRequested().catch(() => null);
    if (guestUser) return guestUser;
    const storedUser = await userManager.getUser();
    if (!storedUser || storedUser.expired) {
      await redirectToLogin();
      return null;
    }
    return storedUser;
  })();
  return authenticationInitialization;
}

const PAGE_SIZE = 20;

export function App() {
  const { t } = useI18n();
  const isMockMode = import.meta.env.VITE_MOCK_MODE === "true";

  useEffect(() => {
    document.title = t("console.meta.title");
  }, [t]);

  if (isMockMode) {
    return <MockApp />;
  }

  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [authError, setAuthError] = useState(false);
  const [activeTab, setActiveTab] = useState<"active" | "history">("active");
  const [activePage, setActivePage] = useState(0);
  const [historyPage, setHistoryPage] = useState(0);
  const [activeFilters, setActiveFilters] = useState<AlertsQueryParams>({ size: PAGE_SIZE });
  const [historyFilters, setHistoryFilters] = useState<AlertsQueryParams>({ size: PAGE_SIZE });
  const [clearMessage, setClearMessage] = useState<"cleared" | "already" | null>(null);
  const [detailId, setDetailId] = useState<string | null>(null);
  const [activeView, setActiveView] = useState<"alerts" | "audit" | "ai" | "ingest" | "weather" | "guestbook">("alerts");
  useEffect(() => {
    let active = true;
    void initializeAuthentication()
      .then(initializedUser => {
        if (active && initializedUser) {
          setUser(initializedUser);
          setReady(true);
        }
      })
      .catch(() => {
        if (active) setAuthError(true);
      });
    return () => { active = false; };
  }, []);

  // 静默续期成功后把新 user 同步到 state：后续请求与 UI 权限判断都基于最新 token。
  useEffect(() => {
    const offChanged = onAccessTokenChanged((next) => {
      if (next) setUser(next);
    });
    const offRenewError = onSilentRenewError(() => {
      // SSO 会话失效时仅提示重新登录，不打断当前页面；下一次请求会拿到 401。
      setAuthError(true);
    });
    return () => {
      offChanged();
      offRenewError();
    };
  }, []);

  const onActiveFilterChange = useCallback(
    (next: Partial<AlertsQueryParams>) => {
      setActiveFilters((p) => ({ ...p, ...next }));
      setActivePage(0);
    },
    [],
  );

  const activeDataset = useActiveAlertDataset(
    user?.access_token ?? null,
    Boolean(user?.access_token),
    activeView === "alerts" && activeTab === "active", // 仅活动告警视图激活时轮询
  );

  // token 失效且无法静默续签时，重定向到 Keycloak 重新登录
  useEffect(() => {
    if (activeDataset.isError && activeDataset.error?.message === "UNAUTHORIZED") {
      void redirectToLogin().catch(() => setAuthError(true));
    }
  }, [activeDataset.isError, activeDataset.error]);

  const onHistoryFilterChange = useCallback(
    (next: Partial<AlertsQueryParams>) => {
      setHistoryFilters((p) => ({ ...p, ...next }));
      setHistoryPage(0);
    },
    [],
  );

  const historyDataset = useHistoryAlertDataset(
    user?.access_token ?? null,
    Boolean(user?.access_token),
    activeView === "alerts" && activeTab === "history", // 仅历史告警视图激活时轮询
  );
  const detailQuery = useAlertDetail(
    user?.access_token ?? null,
    detailId,
    Boolean(user?.access_token)
  );

  // 顶部实时分布看板：单端点 #13 返回全部等级计数与总数（替代按级别并发查 5 次 #1）
  const severitySummary = useSeveritySummary(
    user?.access_token ?? null,
    Boolean(user?.access_token),
  );

  // 切换tab时刷新对应的数据
  const previousTabRef = useRef<"active" | "history">(activeTab);
  useEffect(() => {
    if (previousTabRef.current !== activeTab && user?.access_token) {
      if (activeTab === "active") {
        void activeDataset.refetch();
      } else if (activeTab === "history") {
        void historyDataset.refetch();
      }
    }
    previousTabRef.current = activeTab;
  }, [activeTab, user?.access_token]);

  const whoami = useQuery<WhoAmI>({
    queryKey: ["whoami"],
    queryFn: () => getWhoami(),
    enabled: ready && Boolean(user?.access_token),
    retry: false,
  });

  // whoami 返回 401：清掉本地用户并重新登录。
  // 必须放在 effect 里（原实现写在 render 中，每次渲染都会再发一次跳转 → 页面反复重载）。
  const whoamiUnauthorized =
    whoami.isError && whoami.error.message === "UNAUTHORIZED";
  useEffect(() => {
    if (!whoamiUnauthorized) return;
    void userManager
      .removeUser()
      .then(() => redirectToLogin())
      .catch(() => setAuthError(true));
  }, [whoamiUnauthorized]);

  const canClear = whoami.data?.permissions.some(
    (p) => p.obj === "alert" && p.act === "clear",
  ) ?? false;

  const canIngest = whoami.data?.permissions.some(
    (p) => p.obj === "alert" && p.act === "ingest",
  ) ?? false;

  const canBriefing = whoami.data?.permissions.some(
    (p) => p.obj === "ai" && p.act === "briefing",
  ) ?? false;

  const canConfigureWeather = whoami.data?.permissions.some(
    (p) => p.obj === "weather" && p.act === "configure",
  ) ?? false;

  const canReadGuestbook = whoami.data?.permissions.some(
    (p) => p.obj === "guestbook" && p.act === "read",
  ) ?? false;
  const permissionsLoading = whoami.isPending;

  const handleClear = async (alertId: string, reason?: string | null) => {
    const token = user?.access_token;
    if (!token) return;
    setClearMessage(null);
    const result = await clearAlert(token, alertId, reason ?? null);
    if (result.alreadyCleared) {
      setClearMessage("already");
      await activeDataset.refetch();
      await historyDataset.refetch();
      await severitySummary.refetch();
    } else if (result.success) {
      setClearMessage("cleared");
      await activeDataset.refetch();
      await historyDataset.refetch();
      await severitySummary.refetch();
    }
  };

  if (authError) {
    return (
      <main className="auth-state">
        <section className="state-card" aria-labelledby="auth-error-title">
          <div className="brand-mark" aria-hidden="true">TD</div>
          <h1 className="state-title" id="auth-error-title">{t("console.auth.failedTitle")}</h1>
          <p className="state-description">{t("console.auth.failedDescription")}</p>
          <button
            className="button button-primary"
            onClick={() =>
              void redirectToLogin(true).catch(() => setAuthError(true))
            }
          >
            {t("console.auth.retry")}
          </button>
        </section>
      </main>
    );
  }

  if (!ready) {
    return (
      <main className="auth-state" aria-live="polite">
        <section className="state-card">
          <div className="brand-mark" aria-hidden="true">TD</div>
          <p className="state-title">{t("console.auth.connectingTitle")}</p>
          <p className="state-description">{t("console.auth.connectingDescription")}</p>
        </section>
      </main>
    );
  }

  if (whoami.isError) {
    return (
      <main className="auth-state" role="alert">
        <section className="state-card">
          <h1 className="state-title">{t("console.auth.whoamiFailedTitle")}</h1>
          <p className="state-description">{t("console.auth.whoamiFailedDescription")}</p>
        </section>
      </main>
    );
  }

  return (
    <main className="app-shell">
      <Topbar whoami={whoami.data ?? null} />

      <SeverityDashboard
        summary={severitySummary.data}
        unavailable={severitySummary.isError}
      />

      <section className="dashboard-heading" aria-labelledby="dashboard-title">
        <div>
          <p className="eyebrow">{t("console.eyebrow.alerts")}</p>
          <h2 className="page-title" id="dashboard-title">{t("console.overview.title")}</h2>
          <p className="page-description">{t("console.overview.description")}</p>
        </div>
        <div className="tab-group" role="tablist" aria-label={t("console.tabs.aria")}>
          <button
            role="tab"
            aria-selected={activeView === "alerts" && activeTab === "active"}
            className={`tab-button ${
              activeView === "alerts" && activeTab === "active" ? "tab-active" : ""
            }`}
            onClick={() => {
              setActiveView("alerts");
              setActiveTab("active");
              setDetailId(null);
            }}
          >
            {t("console.tabs.active")}
            {activeDataset.data && <span className="tab-count">{activeDataset.data.total}</span>}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "alerts" && activeTab === "history"}
            className={`tab-button ${
              activeView === "alerts" && activeTab === "history" ? "tab-active" : ""
            }`}
            onClick={() => {
              setActiveView("alerts");
              setActiveTab("history");
              setDetailId(null);
            }}
          >
            {t("console.tabs.history")}
            {historyDataset.data && (
              <span className="tab-count">{historyDataset.data.total}</span>
            )}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "audit"}
            className={`tab-button ${activeView === "audit" ? "tab-active" : ""}`}
            onClick={() => {
              setActiveView("audit");
              setDetailId(null);
            }}
          >
            {t("console.tabs.audit")}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "ai"}
            className={`tab-button ${activeView === "ai" ? "tab-active" : ""}`}
            onClick={() => {
              setActiveView("ai");
              setDetailId(null);
            }}
          >
            {t("console.tabs.ai")}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "ingest"}
            className={`tab-button ${activeView === "ingest" ? "tab-active" : ""}`}
            onClick={() => {
              setActiveView("ingest");
              setDetailId(null);
            }}
          >
            {t("console.tabs.ingest")}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "weather"}
            className={`tab-button ${activeView === "weather" ? "tab-active" : ""}`}
            onClick={() => {
              setActiveView("weather");
              setDetailId(null);
            }}
          >
            {t("console.tabs.weather")}
          </button>
          <button
            role="tab"
            aria-selected={activeView === "guestbook"}
            className={`tab-button ${activeView === "guestbook" ? "tab-active" : ""}`}
            onClick={() => {
              setActiveView("guestbook");
              setDetailId(null);
            }}
          >
            {t("console.tabs.guestbook")}
          </button>
        </div>
      </section>

      {clearMessage && (
        <div className="clear-message">
          {clearMessage === "already"
            ? t("console.clear.alreadyCleared")
            : t("console.clear.cleared")}
        </div>
      )}

      {activeView === "audit" ? (
        <AuditTable accessToken={user?.access_token ?? null} />
      ) : activeView === "ai" ? (
        <AiQueryPanel accessToken={user?.access_token ?? null} />
      ) : activeView === "weather" ? (
        <WeatherPage
          accessToken={user?.access_token ?? null}
          canConfigure={canConfigureWeather}
          permissionsLoading={permissionsLoading}
        />
      ) : activeView === "guestbook" ? (
        <GuestbookPanel
          accessToken={user?.access_token ?? null}
          canRead={canReadGuestbook}
        />
      ) : activeView === "ingest" ? (
        <IngestForm accessToken={user?.access_token ?? null} canIngest={canIngest} />
      ) : detailId !== null ? (
        <section className="detail-view">
          {detailQuery.isError && (
            <div className="error-toast">
              {t("console.detail.loadFailed", {
                message: describeApiError(detailQuery.error, t, "errors.fetchDetail"),
              })}
              <button
                type="button"
                className="button button-quiet button-small"
                onClick={() => setDetailId(null)}
              >
                {t("common.action.back")}
              </button>
            </div>
          )}
          {detailQuery.data && (
            <AlertDetailPanel
              detail={detailQuery.data}
              onBack={() => setDetailId(null)}
              accessToken={user?.access_token ?? null}
              canBriefing={canBriefing}
            />
          )}
        </section>
      ) : (
        activeTab === "active" ? (
          <AlertTable
            items={activeDataset.data?.items ?? []}
            truncated={activeDataset.data?.truncated}
            page={activePage}
            size={PAGE_SIZE}
            canClear={canClear}
            onClear={handleClear}
            onPageChange={setActivePage}
            onRowClick={setDetailId}
            filter={activeFilters}
            onFilterChange={onActiveFilterChange}
          />
        ) : (
          <HistoryTable
            items={historyDataset.data?.items ?? []}
            truncated={historyDataset.data?.truncated}
            page={historyPage}
            size={PAGE_SIZE}
            onPageChange={setHistoryPage}
            onRowClick={setDetailId}
            filter={historyFilters}
            onFilterChange={onHistoryFilterChange}
          />
        )
      )}

      {whoami.data && (
        <section className="profile-card" aria-labelledby="profile-title">
          <div className="profile-heading">
            <div>
              <h2 className="section-title" id="profile-title">{t("console.session.title")}</h2>
              <p className="profile-caption">{t("console.session.caption")}</p>
            </div>
          </div>
          <dl className="profile-grid">
            <div className="profile-item">
              <dt>{t("console.session.username")}</dt>
              <dd>{whoami.data.username}</dd>
            </div>
            <div className="profile-item">
              <dt>{t("console.session.roles")}</dt>
              <dd>{whoami.data.roles.join(", ") || t("common.value.none")}</dd>
            </div>
            <div className="profile-item profile-item-wide">
              <dt>{t("console.session.permissions")}</dt>
              <dd>
                {whoami.data.permissions.map(({ obj, act }) => `${obj}:${act}`).join(", ")}
              </dd>
            </div>
          </dl>
        </section>
      )}
    </main>
  );
}

/**
 * VITE_MOCK_MODE=true 时的静态演示界面。
 * 跳过 Keycloak 认证，直接使用内存模拟数据渲染告警列表、分页、严重度看板与会话卡片，
 * 适合 Cloudflare Pages 等纯静态托管场景下的离线展示。
 */
function MockApp() {
  const { t } = useI18n();
  const PAGE_SIZE = 20;
  const [activeTab, setActiveTab] = useState<"active" | "history">("active");
  const [activePage, setActivePage] = useState(0);
  const [historyPage, setHistoryPage] = useState(0);
  const [clearMessage, setClearMessage] = useState<"mock-disabled" | null>(null);
  const [activeFilters, setActiveFilters] = useState<AlertsQueryParams>({});
  const [historyFilters, setHistoryFilters] = useState<AlertsQueryParams>({});

  const activeData = useMockAlerts(activePage, PAGE_SIZE);
  const historyData = useMockHistoryAlerts(historyPage, PAGE_SIZE);

  // 按级别统计（与真实 SeveritySummary 结构一致）
  const severitySummary = activeData.items.reduce<Record<string, number>>(
    (acc, alert) => {
      acc[alert.severity] = (acc[alert.severity] ?? 0) + 1;
      return acc;
    },
    {} as Record<string, number>,
  );

  const canClear = false;

  const handleClear = async () => {
    setClearMessage("mock-disabled");
    setTimeout(() => setClearMessage(null), 3000);
  };

  usePageClamp(activePage, setActivePage, activeData);
  usePageClamp(historyPage, setHistoryPage, historyData);

  return (
    <main className="app-shell">
      <Topbar whoami={MOCK_WHOAMI} />

      <SeverityDashboard
        summary={{
          counts: {
            CRITICAL: severitySummary["CRITICAL"] ?? 0,
            HIGH: severitySummary["HIGH"] ?? 0,
            MEDIUM: severitySummary["MEDIUM"] ?? 0,
            LOW: severitySummary["LOW"] ?? 0,
            INFO: severitySummary["INFO"] ?? 0,
          },
          total: activeData.total,
        }}
        unavailable={false}
      />

      <section className="dashboard-heading" aria-labelledby="dashboard-title">
        <div>
          <p className="eyebrow">{t("console.eyebrow.alerts")}</p>
          <h2 className="page-title" id="dashboard-title">{t("console.overview.mockTitle")}</h2>
          <p className="page-description">
            {t("console.overview.mockDescription")}
          </p>
        </div>
        <div className="tab-group" role="tablist" aria-label={t("console.tabs.aria")}>
          <button
            role="tab"
            aria-selected={activeTab === "active"}
            className={`tab-button ${activeTab === "active" ? "tab-active" : ""}`}
            onClick={() => setActiveTab("active")}
          >
            {t("console.tabs.active")}
            <span className="tab-count">{activeData.total}</span>
          </button>
          <button
            role="tab"
            aria-selected={activeTab === "history"}
            className={`tab-button ${activeTab === "history" ? "tab-active" : ""}`}
            onClick={() => setActiveTab("history")}
          >
            {t("console.tabs.history")}
            <span className="tab-count">{historyData.total}</span>
          </button>
        </div>
      </section>

      {clearMessage && (
        <div className="clear-message">{t("console.clear.mockDisabled")}</div>
      )}

      {activeTab === "active" ? (
        <AlertTable
          items={activeData.items}
          page={activePage}
          size={activeData.size}
          canClear={canClear}
          onClear={handleClear}
          onPageChange={setActivePage}
          filter={activeFilters}
          onFilterChange={(next) => {
            setActiveFilters((prev) => ({ ...prev, ...next }));
            setActivePage(0);
          }}
        />
      ) : (
        <HistoryTable
          items={historyData.items}
          page={historyPage}
          size={historyData.size}
          onPageChange={setHistoryPage}
          filter={historyFilters}
          onFilterChange={(next) => {
            setHistoryFilters((prev) => ({ ...prev, ...next }));
            setHistoryPage(0);
          }}
        />
      )}

      <section className="profile-card" aria-labelledby="profile-title">
        <div className="profile-heading">
          <div>
            <h2 className="section-title" id="profile-title">{t("console.session.title")}</h2>
            <p className="profile-caption">{t("console.session.mockCaption")}</p>
          </div>
        </div>
        <dl className="profile-grid">
          <div className="profile-item">
            <dt>{t("console.session.username")}</dt>
            <dd>{MOCK_WHOAMI.username}</dd>
          </div>
          <div className="profile-item">
            <dt>{t("console.session.roles")}</dt>
            <dd>{MOCK_WHOAMI.roles.join(", ") || t("common.value.none")}</dd>
          </div>
          <div className="profile-item profile-item-wide">
            <dt>{t("console.session.permissions")}</dt>
            <dd>
              {MOCK_WHOAMI.permissions.map(({ obj, act }) => `${obj}:${act}`).join(", ")}
            </dd>
          </div>
        </dl>
      </section>
    </main>
  );
}
