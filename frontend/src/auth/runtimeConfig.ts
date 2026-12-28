export interface GuestCredentials {
  clientId: string;
  username: string;
  password: string;
}

interface RuntimeConfig {
  keycloakUrl?: string;
  /** 官网首页地址（`APP_HOME_URL`）；为空时控制台回落到同源 `/landing/index.html`。 */
  homeUrl?: string;
  /** 错题整理地址（`APP_LEARN_URL`）；为空时官网不显示入口（ADR-0037）。 */
  learnUrl?: string;
  /** 零售平台地址（`APP_RETAIL_URL`）；个人学习模块。 */
  retailUrl?: string;
  investUrl?: string;
  /** 当前部署版本号（镜像 tag / commit SHA），用于确认部署是否生效。 */
  buildVersion?: string;
  guest?: GuestCredentials;
}

declare global {
  interface Window {
    __TD_CONFIG__?: RuntimeConfig;
  }
}

const DEFAULT_KEYCLOAK_URL = "http://localhost:8081";

/**
 * Keycloak 根地址的解析顺序：
 * 1. 运行期注入的 `window.__TD_CONFIG__`（由后端 `/runtime-config.js` 按 KEYCLOAK_ISSUER_URI 下发）
 * 2. 构建期变量 `VITE_KEYCLOAK_URL`（本地 dev / 静态演示）
 * 3. 默认 http://localhost:8081
 *
 * 运行期下发让同一个前端产物可以复用到不同端口/域名，不必为换入口重新构建。
 * 服务器上只保留域名入口（https://app.kevivian.com）；用 IP 访问会被 nginx 301 到域名，
 * 因此这里不再有「IP 直连」的 authority 特判。
 */
export function keycloakBaseUrl(): string {
  const runtime = window.__TD_CONFIG__?.keycloakUrl;
  const buildTime = import.meta.env.VITE_KEYCLOAK_URL as string | undefined;
  return (runtime || buildTime || DEFAULT_KEYCLOAK_URL).replace(/\/+$/, "");
}

/**
 * 错题整理入口地址。
 *
 * 生产由 `APP_LEARN_URL` 下发（learn.<域名>，与控制台不同源）；本地栈没有该配置时
 * 回落到同源 `/learn/index.html`，这样 `npm run dev` 也能直接打开错题整理。
 */
export function learnBaseUrl(): string {
  const runtime = window.__TD_CONFIG__?.learnUrl;
  if (runtime) return runtime.replace(/\/+$/, "");
  return "";
}

/**
 * 官网「错题整理」入口的 href。
 * 生产是运行期下发的域名；本地 dev 回落到 Vite 的第二个入口页。
 * 返回空串表示当前环境没有入口，官网不显示按钮。
 */
export function learnEntryHref(): string {
  const base = learnBaseUrl();
  if (base) return `${base}/`;
  return import.meta.env.DEV ? "/learn/index.html" : "";
}

/**
 * 零售平台入口地址（个人学习模块）。
 * 生产由 `APP_RETAIL_URL` 下发；本地 dev 回落到 Vite 的 retail 入口页。
 */
export function retailEntryHref(): string {
  const runtime = window.__TD_CONFIG__?.retailUrl;
  if (runtime) return `${runtime.replace(/\/+$/, "")}/`;
  return import.meta.env.DEV ? "/retail/index.html" : "";
}

/**
 * 游客只读账号凭据（后端 `/runtime-config.js` 下发）。
 * 未配置或后端关闭时返回 null，官网按钮与 `?guest=1` 入口都随之失效。
 */
export function investEntryHref(): string {
  const runtime = window.__TD_CONFIG__?.investUrl;
  if (runtime) return `${runtime.replace(/\/+$/, "")}/`;
  return import.meta.env.DEV ? "/invest/index.html" : "";
}

/** 当前部署版本号；本地 dev 未注入时返回 "dev"。 */
export function buildVersion(): string {
  return (window.__TD_CONFIG__?.buildVersion || "dev").trim();
}

export function guestCredentials(): GuestCredentials | null {
  const guest = window.__TD_CONFIG__?.guest;
  if (!guest || !guest.clientId || !guest.username || !guest.password) return null;
  return guest;
}
