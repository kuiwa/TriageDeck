# ADR-0014 合并后在 CI 构建并打包前端

## 状态
已决策（决策第 4 条「仓库保留静态文件作为非 Docker 本地运行后备」已由 ADR-0032 §7 取消：静态产物不再入库）

## 日期
2026-12-04

## 背景
前端源码位于 `frontend/`，`npm run build` 将文件生成到被 Git 忽略的 `frontend/dist/`。当前应用使用 `app/src/main/resources/static/` 中已提交的构建产物；Dockerfile 只构建后端，因此前端变更需要开发者本地构建并提交静态文件，容易遗漏或产生源码与产物不一致。

## 决策
- CI 仅在 `push` 到 `main` 时安装 Node.js 依赖并运行 `npm run build`；无论是 PR 合并还是直接 push 到 `main` 都会触发，PR 检查和其他分支 push 不运行前端构建。
- Docker 镜像构建使用独立 Node.js 阶段构建前端，将新生成的 `dist` 替换应用静态资源后再构建 Boot JAR。
- 不在 CI 中自动提交前端构建产物；发布镜像包含与该提交源码对应的前端文件。
- 仓库中现有静态文件暂作非 Docker 本地运行的后备资源；镜像构建时会用新产物完整替换，避免遗留旧 hash 文件。

## 实施计划
1. 在 `.github/workflows/ci.yml` 中加入仅对 `main` push 生效的 Node.js 设置、`npm ci` 与 `npm run build`。
2. 在 `Dockerfile` 中增加前端构建阶段，并将生成文件放入应用静态资源目录。
3. 保持 CI/CD 触发链路与现有镜像发布流程不变。
4. 验证前端构建与 Docker 镜像构建。

## 后果
- 正面：合并后的 CI/CD 镜像使用对应源码生成的前端资源，不再要求为部署更新而本地构建并提交文件。
- 负面：main push 的 CI 校验和 Docker 镜像构建会分别构建一次前端；镜像构建需要 Node.js 基础镜像与 npm 依赖安装。
