## 任务号 / Task

<!-- 例如 T05(alert)、T-OPS-07；没有任务号时写 Change 摘要 -->

## 变更摘要

<!-- 做了什么、为什么 -->

## 验收

- [ ] `./gradlew test`
- [ ] `cd frontend && npm run build`
- [ ] 本地/线上手测（写明路径与预期）

## 回滚点

<!-- 回滚提交/镜像 tag/开关；说明是否有数据或契约影响 -->

## 风险

- [ ] 合并到 `main` 会触发 CD，自动部署生产（镜像 tag = 合并后的 main SHA）
- [ ] 涉及 DDL / 接口契约 / 新依赖（若有，必须先改契约/ADR 并说明）
- [ ] 需要手工配置（服务端配置文件、Keycloak、GitHub 设置等）

## 自动合并

- 需要自动合并时，给本 PR 打 `automerge` 标签；CI 的 `test` 通过后自动 squash 合并。
- 不需要时不要打标签；已开启的可执行 `gh pr merge <number> --disable-auto` 取消。
