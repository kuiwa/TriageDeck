# T-OPS-07 CD：单文件属主不再阻断部署（原子替换）

## 输入

- 用户给的 CD 失败日志：
  `Deployment aborted: file /opt/triagedeck/docker-compose.yml is not writable by <deploy>`
  （GitHub Actions 对用户名做了掩码）。
- 相关文件：`scripts/deploy-server.sh`、`docs/ops/cd-deployment.md`、ADR-0024 遗留的
  `require_writable_target` 预检。

## 过程

一次通过（先定位到 ADR-0024 引入的文件级可写性预检，再确认 `install`/`>>`/`sed -i` 都依赖
目标文件本身可写），因此改为「目录可写 + 同目录临时文件 + `mv`」的原子替换。
用脚本抽取辅助函数做了三组行为测试：`444` 文件可替换、`.env` 可追加/改写、`555` 目录被拒绝。
`bash -n` 通过。

## 人工改动

无。服务器无需再执行 `sudo chown` 单个文件；目录权限仍按 `docs/ops/cd-deployment.md`
保持 `2775`。
