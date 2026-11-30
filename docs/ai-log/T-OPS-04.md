# T-OPS-04 执行记录（Keycloak 切换到 PostgreSQL）

- 本任务给模型读了什么：`docker-compose.yml`（keycloak 段）、`scripts/start-stack.sh`（依赖补齐/启动流程）、`README.md` §5.1、现场证据（keycloak 容器 `KC_DB*` 环境、`/opt/keycloak/data/h2`、postgres 库列表）。
- 一次通过还是返工几次：配置一次改完；运行期 keycloak 在 x86_64 模拟下启动 155s（首次在 PG 建 87 张表 + 导入 realm），属预期。
- 人工改了哪里：无。

## 现场事实（改动前）

```text
docker exec keycloak env | grep '^KC_DB'   → 空（dev 模式默认内嵌 H2）
ls /opt/keycloak/data/h2                    → keycloakdb.mv.db / keycloakdb.trace.db
pg_database                                 → postgres, template0, template1, triagedeck（无 keycloak 库）
```

即：PostgreSQL 只被 app 使用；Keycloak 用的是容器可写层里的 H2，异常终止会损坏。

## 改动

| 文件 | 变化 |
|---|---|
| `docker-compose.yml` | keycloak 增加 `KC_DB=postgres`、`KC_DB_URL=jdbc:postgresql://postgres:5432/keycloak`、`KC_DB_USERNAME/PASSWORD`；新增 `depends_on: postgres(service_healthy)`；仍 `start-dev --import-realm` |
| `scripts/start-stack.sh` | 依赖补齐改为表驱动（`app→postgres,kafka,keycloak`；`keycloak→postgres`，循环收敛）；选 keycloak 时先 `up postgres` 再**幂等建库**（`CREATE DATABASE keycloak OWNER triagedeck`） |
| `README.md` §5.1 | 说明 Keycloak 用 PostgreSQL 独立库、手工建库命令、旧 H2 配置升级方式 |

## 验收

```text
docker compose exec postgres psql -U triagedeck -d postgres -c "CREATE DATABASE keycloak OWNER triagedeck"  → CREATE DATABASE
docker compose rm -sf keycloak && docker compose up -d keycloak
  → keycloak waits postgres Healthy，随后 Started
keycloak 启动日志             → Installed features: [... jdbc-postgresql ...]；started in 155.410s
docker inspect keycloak       → health=healthy failing=0
keycloak 库表数               → 87
select name from realm        → master / triagedeck（realm 已导入）
/realms/triagedeck/.well-known/openid-configuration → 200
/opt/keycloak/data/h2         → none（不再用 H2）
app /actuator/health          → 200
```
