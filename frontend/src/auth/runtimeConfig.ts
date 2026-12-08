interface RuntimeConfig {
  keycloakUrl?: string;
}

declare global {
  interface Window {
    __TD_CONFIG__?: RuntimeConfig;
  }
}

const DEFAULT_KEYCLOAK_URL = "http://localhost:8081";

/** 当前是否为通过服务器 IP 直连访问（非 localhost、非生产域名）。 */
function isIpDirectOrigin(origin: string): boolean {
  try {
    const url = new URL(origin);
    const host = url.hostname;
    if (host === "localhost" || host === "127.0.0.1" || host === "::1") return false;
    if (origin === "https://app.kevivian.com") return false;
    return true;
  } catch {
    return false;
  }
}

/**
 * Keycloak 根地址的解析顺序：
 * 1. 用户通过服务器 IP 直连访问时，使用当前 origin（Keycloak 经由 nginx 同源代理 /realms/ → keycloak:8081）
 * 2. 运行期注入的 `window.__TD_CONFIG__`（由后端 `/runtime-config.js` 按 KEYCLOAK_ISSUER_URI 下发）
 * 3. 构建期变量 `VITE_KEYCLOAK_URL`（本地 dev / 静态演示）
 * 4. 默认 http://localhost:8081
 *
 * 有了第 1 步，IP 直连登录不会跳转到未备案域名而被 SNI 拦截。
 * 有了第 2 步，同一个前端产物可以在不同端口组合下复用，不必为换端口重新构建。
 */
export function keycloakBaseUrl(): string {
  // 用户通过服务器 IP 直连访问时，Keycloak 经由 nginx 同源代理（/realms/ → keycloak:8081），
  // 强制使用端口 80（默认 HTTP 端口），避免 OIDC 请求直接打 app:8080
  //（app 不代理 /realms/，会返回 401）以及避免跳转到未备案域名被 SNI 拦截。
  if (isIpDirectOrigin(window.location.origin)) {
    const url = new URL(window.location.origin);
    url.port = "80";
    return url.toString();
  }
  const runtime = window.__TD_CONFIG__?.keycloakUrl;
  const buildTime = import.meta.env.VITE_KEYCLOAK_URL as string | undefined;
  return (runtime || buildTime || DEFAULT_KEYCLOAK_URL).replace(/\/+$/, "");
}
