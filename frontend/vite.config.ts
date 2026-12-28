import { defineConfig, loadEnv } from "vite";
import type { Plugin } from "vite";
import react from "@vitejs/plugin-react";

interface GuestDevConfig {
  clientId: string;
  username: string;
  password: string;
}

/**
 * dev server 里模拟后端下发的 /runtime-config.js。
 * 生产由 app 的 RuntimeConfigController 提供同一路径，前端因此不需要构建期注入端口。
 */
function runtimeConfigPlugin(
  keycloakUrl: string,
  guest: GuestDevConfig | null,
  serveRuntimeConfig: boolean,
  learnRoot: boolean,
  retailRoot: boolean,
  investRoot: boolean
): Plugin {
  const config: Record<string, unknown> = { keycloakUrl };
  if (guest) config.guest = guest;
  const body = `window.__TD_CONFIG__ = ${JSON.stringify(config)};\n`;
  return {
    name: "triagedeck-runtime-config",
    configureServer(server) {
      // 连接服务器后端时由 Vite proxy 原样转发服务器的 /runtime-config.js，
      // 保证 OIDC authority 与服务端 issuer 一致。
      if (serveRuntimeConfig) {
        server.middlewares.use("/runtime-config.js", (_req, res) => {
          res.setHeader("Content-Type", "application/javascript;charset=UTF-8");
          res.setHeader("Cache-Control", "no-store");
          res.end(body);
        });
      }
      // 学习中心的 OIDC 回调路径在 dev 下没有对应静态文件（生产由后端 forward 到
      // learn/index.html），这里直接改写请求，避免落到控制台 SPA 或 404。
      // 不依赖 @types/node：url 用一个最小结构断言取/写，避免引入 node 类型。
      server.middlewares.use((req, _res, next) => {
        const mutable = req as unknown as { url?: string };
        // tsconfig.node.json 的 lib 目标较低，这里用 indexOf 而不是 startsWith
        if (mutable.url !== undefined) {
          const queryIndex = mutable.url.indexOf("?");
          const path = queryIndex < 0 ? mutable.url : mutable.url.slice(0, queryIndex);
          const query = queryIndex < 0 ? "" : mutable.url.slice(queryIndex);
          // learnRoot：5174 根路径模拟 learn.kevivian.com，回调用 /callback
          // （Keycloak 仅放行 localhost:5174/callback，不放行 /learn/callback）。
          if (path.indexOf("/learn/callback") === 0 || (learnRoot && (path === "/" || path === "/callback"))) {
            mutable.url = "/learn/index.html" + query;
          }
          // retailRoot：5175 根路径模拟 retail.kevivian.com，回调用 /callback；
          // 生产子域回调用 /retail/callback。
          if (
            path.indexOf("/retail/callback") === 0
            || (retailRoot && (path === "/" || path === "/callback"))
          ) {
            mutable.url = "/retail/index.html" + query;
          }
          // investRoot：5176 根路径模拟 invest.kevivian.com，回调用 /callback；
          // 生产子域回调用 /invest/callback（ADR-0143）。
          if (
            path.indexOf("/invest/callback") === 0
            || (investRoot && (path === "/" || path === "/callback"))
          ) {
            mutable.url = "/invest/index.html" + query;
          }
        }
        next();
      });
    }
  };
}

export default defineConfig(({ mode }) => {
  // 不依赖 @types/node：loadEnv 的 envDir 用相对路径即可（相对 vite.config.ts 所在目录）
  const env = loadEnv(mode, ".", "");
  const remoteBackend = (env.VITE_DEV_BACKEND || "").trim().replace(/\/+$/, "");
  const learnRoot = env.VITE_DEV_LEARN_ROOT === "true";
  const retailRoot = env.VITE_DEV_RETAIL_ROOT === "true";
  const investRoot = env.VITE_DEV_INVEST_ROOT === "true";
  const keycloakUrl = env.VITE_KEYCLOAK_URL || "http://localhost:8081";
  // dev 下也模拟游客入口：账号与密码跟 docker-compose 的 KC_DEMO_GUEST_PASSWORD 对齐。
  // 置 VITE_GUEST_ENABLED=false 可关闭；密码留空则不注入 guest 字段。
  const guest = env.VITE_GUEST_ENABLED === "false" ? null : {
    clientId: env.VITE_GUEST_CLIENT_ID || "triagedeck-guest",
    username: env.VITE_GUEST_USERNAME || "guest",
    password: env.KC_DEMO_GUEST_PASSWORD || env.VITE_GUEST_PASSWORD || "change-me-guest",
  };

  return {
    plugins: [react(), runtimeConfigPlugin(keycloakUrl, guest, remoteBackend === "", learnRoot, retailRoot, investRoot)],
    server: {
      // Codespaces / 容器里必须监听 0.0.0.0，端口转发才能把请求接进来。
      host: true,
      // Vite 6 会拒绝 Host 不在白名单的请求（"Blocked request. This host is not allowed."）。
      // 开发服务器只在容器内使用，这里放开 Host 校验，避免 *.app.github.dev 被 403。
      // 注意：若直接打开 https://<codespace>-5173.app.github.dev，还需让 HMR 走 443，
      // 否则 Vite 客户端会反复重连/整页重载；推荐统一用 http://localhost:5173 访问。
      allowedHosts: true,
      proxy: remoteBackend
        ? {
            "/api": { target: remoteBackend, changeOrigin: true },
            "/runtime-config.js": { target: remoteBackend, changeOrigin: true }
          }
        : {
            "/api": "http://localhost:8080"
          }
    },
    build: {
      outDir: "dist",
      rollupOptions: {
        // 两个入口：
        //   index.html          → 控制台 SPA（部署在 classpath:/static/index.html）
        //   landing/index.html  → 官网首页（部署在 classpath:/static/landing/index.html，
        //                          由 nginx 在根域 / 上直接反代）
        //   learn/index.html    → 学习中心（部署在 classpath:/static/learn/index.html，
        //                          由 nginx 在 learn.<域名> / 上反代；ADR-0037）
        // 相对路径由 Vite 按 root（frontend/）解析；不用 path.resolve 是为了不引入 @types/node。
        input: {
          main: "index.html",
          landing: "landing/index.html",
          learn: "learn/index.html",
          retail: "retail/index.html",
          invest: "invest/index.html"
        }
      }
    }
  };
});
