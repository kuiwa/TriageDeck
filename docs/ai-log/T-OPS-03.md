# T-OPS-03 执行记录（keycloak H2 损坏的诊断提示）

- 本任务给模型读了什么：`scripts/start-stack.sh`（失败诊断段）、`README.md` §5.1、现场证据（`docker logs triagedeck-keycloak-1`、`docker inspect` 的 Mounts / Health、`colima list`、Keycloak realm discovery）。
- 一次通过还是返工几次：一次通过；仅 `bash -n` 校验 + 实机确认 keycloak 恢复、app 重新拉起。
- 人工改了哪里：无。

## 现场诊断（用户报告“起不来了”）

```text
colima list → default Running x86_64 2 4GiB 100GiB docker   （扩容已生效：2 CPU / 4GiB）
keycloak Mounts → 仅 realm-export.json 只读 bind（H2 数据在容器可写层，未挂卷）
keycloak 日志 → WARN Datasource '<default>': File corrupted while reading record:
                        "/opt/keycloak/data/h2/keycloakdb.mv.db"
                ERROR Failed to start server in (development) mode / Failed to obtain JDBC connection
```

结论：不是内存问题，而是 Keycloak dev 模式的内嵌 H2 在异常终止（OOMKill / 强杀 / Colima 停机）后文件损坏 →
`docker compose up --wait` 在 246s 判 keycloak unhealthy，app 因依赖失败未启动。

实际状态：该容器后来自己重试成功（`health=healthy`、realm discovery 200），说明 H2 只损坏了部分记录且被回滚；
但文件已不可靠，建议重建容器。

## 改动

| 文件 | 变化 |
|---|---|
| `scripts/start-stack.sh` | 失败诊断里增加专用提示：日志出现 `File corrupted while reading record` 时打印重建命令 `docker compose rm -sf keycloak && docker compose up -d keycloak`，并说明 realm 会由 `--import-realm` 重新导入 |
| `README.md` §5.1 | 补充该故障的成因与一键修复命令 |

## 验收

```text
bash -n scripts/start-stack.sh        → 0
docker compose up -d app              → app 重建并启动
docker compose ps                     → app/kafka/keycloak/postgres + kafka-init 正常
curl localhost:8081/realms/triagedeck/.well-known/openid-configuration → 200
curl localhost:8080/actuator/health   → 200
```
