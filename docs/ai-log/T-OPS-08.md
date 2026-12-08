# T-OPS-08 官网 `/runtime-config.js` 404 导致游客按钮消失

## 输入

- 用户提供的浏览器报错：
  `GET https://kevivian.com/runtime-config.js → 404`、`GET https://kevivian.com/favicon.ico → 404`。
- 相关文件：`deploy/nginx/triagedeck-landing.conf`、`frontend/landing/index.html`、
  `frontend/index.html`、`security` 的静态资源放行列表、`docs/ops/reverse-proxy.md`、ADR-0028。

## 过程

一次定位：先 `curl` 对比两个域名，`app.kevivian.com/runtime-config.js` 返回 200 且含 guest 凭据，
根域 404；再看根域 site 是精确白名单（`location / { return 404; }`），确认漏了该路径。
favicon 则是 jar 内根本没有该文件，nginx 代理到 8080 也是 404。
改动只在 nginx 模板 + 两个入口 HTML + 一个 SVG 图标，并重新构建、同步 `app/src/main/resources/static`。
`npm run build` 通过；本机没有 nginx，`nginx -t` 留到服务器执行。

## 人工改动

无代码改动。需要在服务器执行一次
`cd /opt/triagedeck && sudo ./scripts/install-reverse-proxy.sh`
重装 site（CD 不下发 nginx 配置）。
