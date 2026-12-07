/**
 * 官网首页的 app 入口解析。
 *
 * 生产：官网在 https://kevivian.com，控制台在 https://app.kevivian.com，两者不同源，
 *       localStorage 不互通，所以用 ?lang= 把当前语言带给 app（app 启动时由 initLocale 消费）。
 * 本地：落地页与 app 是同一个 Vite dev server（/landing/index.html 与 /），
 *       此时必须跳到同源根路径，否则会跳到线上环境。
 */
import { LOCALE_QUERY_PARAM, type Locale } from "../shared/i18n";

const PRODUCTION_APP_URL = "https://app.kevivian.com";

function resolveAppOrigin(): string {
  const configured = import.meta.env.VITE_APP_URL;
  if (configured) return configured.replace(/\/+$/, "");
  if (import.meta.env.DEV) return window.location.origin;
  return PRODUCTION_APP_URL;
}

/** 控制台入口（未登录时 app 会自动发起 OIDC 登录）。 */
export function buildAppLoginUrl(locale: Locale): string {
  const url = new URL(resolveAppOrigin());
  url.searchParams.set(LOCALE_QUERY_PARAM, locale);
  return url.toString();
}
