/**
 * 官网首页的 app 入口解析。
 *
 * 生产：官网在 https://kevivian.com，控制台在 https://app.kevivian.com，两者不同源，
 *       localStorage 不互通，所以用 ?lang= 把当前语言带给 app（app 启动时由 initLocale 消费）。
 * 本地：落地页与 app 是同一个 Vite dev server（/landing/index.html 与 /），
 *       此时必须跳到同源根路径，否则会跳到线上环境。
 */
import { DEFAULT_LOCALE, LOCALE_QUERY_PARAM, type Locale } from "../shared/i18n";

const PRODUCTION_APP_URL = "https://app.kevivian.com";

/** 当前是否为通过服务器 IP 直连访问（非 localhost、非生产域名）。 */
function isIpDirectOrigin(origin: string): boolean {
  try {
    const url = new URL(origin);
    const host = url.hostname;
    if (host === "localhost" || host === "127.0.0.1" || host === "::1") return false;
    if (origin === PRODUCTION_APP_URL) return false;
    return true;
  } catch {
    return false;
  }
}

function resolveAppOrigin(): string {
  const configured = import.meta.env.VITE_APP_URL;
  if (configured) return configured.replace(/\/+$/, "");
  if (import.meta.env.DEV) return window.location.origin;
  // 用户通过服务器 IP 直连落地页时，登录入口使用当前 origin 的端口 80，
  // 经由服务器 nginx 代理 /realms/ → keycloak:8081，避免直接打 app:8080
  //（app 不代理 /realms/，会返回 401）以及避免跳转到未备案域名被 SNI 拦截。
  if (isIpDirectOrigin(window.location.origin)) {
    const url = new URL(window.location.origin);
    url.port = "80";
    return url.toString();
  }
  return PRODUCTION_APP_URL;
}

/**
 * 控制台入口（未登录时 app 会自动发起 OIDC 登录）。
 *
 * 中文是默认语言，?lang=zh 不改变任何行为；而带查询参数的入口在
 * 部分网络下不可达（2026-12-07 线上复现：裸地址 200，带 ?lang= 无法访问）。
 * 因此默认语言直接使用裸地址，只有非默认语言才附加参数。
 */
export function buildAppLoginUrl(locale: Locale): string {
  const url = new URL(resolveAppOrigin());
  if (locale !== DEFAULT_LOCALE) {
    url.searchParams.set(LOCALE_QUERY_PARAM, locale);
  }
  return url.toString();
}
