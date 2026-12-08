#!/usr/bin/env bash
# 把 keycloak/triagedeck-spa-client.patch.json 同步到运行中的 Keycloak realm。
#
# 为什么需要：`start-dev --import-realm` 只在 realm 不存在时导入，改 realm-export.json
# 不会更新已有 realm。客户端的 redirectUris / webOrigins / attributes（PKCE、post-logout）
# 以 patch 文件为唯一副本，本脚本用 kcadm 幂等覆盖这些字段（不动用户、口令、其他 client）。
#
# 用法：
#   ./scripts/sync-keycloak-client.sh                 # 本地栈（docker-compose.yml）
#   TD_COMPOSE=server ./scripts/sync-keycloak-client.sh   # 服务器栈（含 compose.server.yml）
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

compose_args=(-f docker-compose.yml)
if [[ "${TD_COMPOSE:-}" == "server" ]]; then
  compose_args+=(-f compose.server.yml)
fi

docker compose "${compose_args[@]}" --profile init run --rm --no-deps keycloak-init
