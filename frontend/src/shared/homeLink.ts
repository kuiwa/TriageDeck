/**
 * 控制台「返回首页」的目标地址。
 *
 * 生产：官网在 https://kevivian.com，控制台在 https://app.kevivian.com，两者不同源，
 *      地址由后端 `/runtime-config.js` 的 `homeUrl`（`APP_HOME_URL`）下发。
 * 本地：Vite dev 与 docker 全栈都只起一个 app，官网就是同一产物里的 /landing/index.html，
 *      因此未配置时回退到同源相对路径，不会把本地用户带去线上。
 */
const SAME_ORIGIN_HOME_PATH = "/landing/index.html";

export function buildHomeUrl(): string {
  const configured = window.__TD_CONFIG__?.homeUrl;
  if (configured) return configured;
  return SAME_ORIGIN_HOME_PATH;
}
