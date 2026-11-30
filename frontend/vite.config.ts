import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  plugins: [react()],
  server: {
    // Codespaces / 容器里必须监听 0.0.0.0，端口转发才能把请求接进来。
    host: true,
    // Vite 6 会拒绝 Host 不在白名单的请求（"Blocked request. This host is not allowed."）。
    // 开发服务器只在容器内使用，这里放开 Host 校验，避免 *.app.github.dev 被 403。
    // 注意：若直接打开 https://<codespace>-5173.app.github.dev，还需让 HMR 走 443，
    // 否则 Vite 客户端会反复重连/整页重载；推荐统一用 http://localhost:5173 访问。
    allowedHosts: true,
    proxy: {
      "/api": "http://localhost:8080"
    }
  },
  build: {
    outDir: "dist"
  }
});
