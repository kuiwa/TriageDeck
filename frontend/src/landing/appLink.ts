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

function resolveAppOrigin(): string {
  const configured = import.meta.env.VITE_APP_URL;
  if (configured) return configured.replace(/\/+$/, "");
  // 本地开发时落地页与 app 是同一个 Vite dev server，必须跳到同源根路径。
  if (import.meta.env.DEV) return window.location.origin;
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

/**
 * 游客只读入口：带上 `?guest=1`，app 启动时用 `/runtime-config.js` 下发的只读账号做一次登录。
 * 语言参数照常携带；后端未启用游客入口时 app 会退回正常登录页。
 */
export function buildGuestLoginUrl(locale: Locale): string {
  const url = new URL(buildAppLoginUrl(locale));
  url.searchParams.set("guest", "1");
  return url.toString();
}

/** 后端是否下发了游客凭据（官网据此决定是否显示游客按钮）。 */
export function guestLoginAvailable(): boolean {
  const guest = window.__TD_CONFIG__?.guest;
  return Boolean(guest && guest.username && guest.password);
}
