interface RuntimeConfig {
  keycloakUrl?: string;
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
 * 有了第 1 步，同一个前端产物可以在不同端口组合下复用，不必为换端口重新构建。
 * IP 直连登录时，OIDC 请求走当前 origin，由服务器 nginx 统一代理 /realms/ → keycloak:8081
 *（见 docs/adr/0023-nginx-ip-direct-entry.md），前端无需关心 Keycloak 端口。
 */
export function keycloakBaseUrl(): string {
  const runtime = window.__TD_CONFIG__?.keycloakUrl;
  const buildTime = import.meta.env.VITE_KEYCLOAK_URL as string | undefined;
  return (runtime || buildTime || DEFAULT_KEYCLOAK_URL).replace(/\/+$/, "");
}
