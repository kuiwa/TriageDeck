# T-OPS-01 执行记录（start-stack：app 依赖补齐 + 失败可诊断）

- 本任务给模型读了什么：`AGENTS.md`（§6 常用命令）、`docker-compose.yml`（`app.depends_on` 四个依赖与健康检查）、`Dockerfile`、`scripts/start-stack.sh`、容器现场（`docker logs triagedeck-app-1`、`docker inspect` 的 ExitCode/OOMKilled/MemTotal）。
- 一次通过还是返工几次：脚本一次改完，两次实测通过（选项 5「仅 app」、选项 2「仅 postgres」），无代码返工。
- 人工改了哪里：无。

## 现场诊断（用户报告的失败）

1. `triagedeck-app-1` `Exited (1)`，日志根因：`org.apache.kafka.common.config.ConfigException: No resolvable bootstrap urls given in bootstrap.servers`。
2. 容器 env 正常（`KAFKA_BOOTSTRAP_SERVERS=kafka:9092`），真正原因是 **kafka 容器已被 OOMKill**：
   `docker inspect triagedeck-kafka-1` → `ExitCode=137`、`OOMKilled=true`。kafka 不在运行时 `kafka` 这个主机名无法解析，app 侧就表现为“没有可用的 bootstrap 地址”。
3. `docker info` → `MemTotal≈1965MB`，而 postgres+kafka(1G heap)+keycloak+app 同时运行远超此值。
4. 脚本原逻辑的缺陷：选「仅 app」只打印 `WARN` 不补依赖，随后用 `--no-deps` 启动 → app 必挂；且 `set -e` 会在 `up --wait` 失败时直接退出，不打印任何容器状态。

## 改动（`scripts/start-stack.sh`）

| 项 | 改前 | 改后 |
|---|---|---|
| 选「仅 app」 | 仅 WARN | **自动补齐** `postgres kafka keycloak` |
| kafka 本次新建 | 不建 topic | 自动跑一次 `kafka-init`（并等待 exit，最多 180s） |
| 停止范围 | 选中服务（含自动补齐项） | 只停**用户显式选中**的服务 |
| 内存预检 | 无 | `MemTotal<4GB` 时 WARN，给出 ≥6GB 建议与原因 |
| `up --wait` 失败 | `set -e` 静默退出 | 捕获退出码，打印异常容器的 `state/exit/oom/health` + 最近 20 行日志 + 常见原因，最后以原退出码退出 |
| `--wait-timeout` | 240s | 420s（keycloak 首启 60~120s + app 健康检查 30×10s） |

同时补充 `README.md` §5.1 的脚本行为说明。

## 验收

```text
bash -n scripts/start-stack.sh                                   → OK
printf '5\nY\nN\n' | bash scripts/start-stack.sh                 → 自动补齐依赖 + 内存 WARN + 四容器 healthy + kafka-init 建 topic + "TriageDeck is ready"
printf '2\nN\nN\n' | bash scripts/start-stack.sh                 → 仅 postgres，无补齐
curl -s localhost:8080/actuator/health                           → 200 {"status":"UP"}
docker exec triagedeck-kafka-1 .../kafka-topics.sh --list        → alert.ingested / alert.cleared / 两个 .dlt / __consumer_offsets
```
