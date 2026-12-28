#!/usr/bin/env bash
# 投资助手备用账号管理脚本（ADR-0143）：应用内管理页不可用时，用 kcadm 创建/停用/重置 invest 用户。
# 用法：
#   ./scripts/invest-users.sh create <username-or-email> [email] [displayName]
#   ./scripts/invest-users.sh grant-role <username-or-email>
#   ./scripts/invest-users.sh disable <username-or-email>
#   ./scripts/invest-users.sh reset-password <username-or-email>
#   ./scripts/invest-users.sh list
# 前置：keycloak 容器运行；KEYCLOAK_ADMIN_PASSWORD 可来自环境变量，或自动读取
#       .env / /opt/triagedeck/.env（脚本不会输出密码）。
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

if [[ -z "${KEYCLOAK_ADMIN_PASSWORD:-}" ]]; then
  for env_file in "${TD_ENV_FILE:-}" "$REPO_ROOT/.env" "/opt/triagedeck/.env"; do
    [[ -n "$env_file" && -r "$env_file" ]] || continue
    value="$(sed -n 's/^KEYCLOAK_ADMIN_PASSWORD=//p' "$env_file" | tail -n 1)"
    if [[ -n "$value" ]]; then
      KEYCLOAK_ADMIN_PASSWORD="$value"
      break
    fi
  done
fi
: "${KEYCLOAK_ADMIN_PASSWORD:?KEYCLOAK_ADMIN_PASSWORD is required (set it or provide .env)}"

compose_args=(-f docker-compose.yml)
if [[ "${TD_COMPOSE:-}" == "server" || "$REPO_ROOT" == "/opt/triagedeck" ]]; then
  [[ -f "$REPO_ROOT/compose.server.yml" ]] && compose_args+=(-f compose.server.yml)
fi
kc() {
  if command -v docker >/dev/null 2>&1 && docker compose "${compose_args[@]}" ps keycloak >/dev/null 2>&1; then
    docker compose "${compose_args[@]}" exec -T keycloak /opt/keycloak/bin/kcadm.sh "$@"
  else
    docker exec -i triagedeck-keycloak-1 /opt/keycloak/bin/kcadm.sh "$@"
  fi
}
realm="${KEYCLOAK_REALM:-triagedeck}"
kc config credentials --server http://localhost:8080 --realm master --user admin \
  --password "$KEYCLOAK_ADMIN_PASSWORD" >/dev/null

gen_password() {
  # 生成满足复杂度的一次性临时密码
  LC_ALL=C tr -dc 'A-Za-z2-9' </dev/urandom | head -c 12 | sed 's/^/Td#/;s/$/#9/' || true
}

find_uid() {
  local username="$1"
  local uid
  uid="$(kc get users -r "$realm" -q username="$username" --fields id --format csv --noquotes | tail -n 1 | tr -d '[:space:]' || true)"
  if [[ -z "$uid" && "$username" == *@* ]]; then
    uid="$(kc get users -r "$realm" -q email="$username" --fields id --format csv --noquotes | tail -n 1 | tr -d '[:space:]' || true)"
  fi
  printf '%s' "$uid"
}

ensure_invest_role() {
  local uid="$1"
  kc add-roles -r "$realm" --uid "$uid" --rolename invest-user >/dev/null
}

action="${1:-}"
case "$action" in
  create)
    username="${2:?usage: create <username-or-email> [email] [displayName]}"
    if [[ "$username" == *@* ]]; then
      # realm 开启 registrationEmailAsUsername：邮箱即用户名
      email="${3:-$username}"
      username="$email"
    else
      email="${3:-${username}@triagedeck.local}"
    fi
    display="${4:-$username}"
    password="$(gen_password)"
    existing="$(find_uid "$username")"
    if [[ -n "$existing" ]]; then
      echo "user already exists: $username (run grant-role to assign invest-user)" >&2
      exit 1
    fi
    kc create users -r "$realm" -s username="$username" -s enabled=true -s email="$email" \
      -s firstName="$display" -s lastName="" -s emailVerified=true \
      -s 'requiredActions=["UPDATE_PASSWORD"]' >/dev/null
    uid="$(find_uid "$username")"
    kc set-password -r "$realm" --userid "$uid" --new-password "$password" --temporary=true >/dev/null
    ensure_invest_role "$uid"
    echo "created user=$username email=$email role=invest-user temporaryPassword=$password"
    ;;
  grant-role)
    username="${2:?usage: grant-role <username-or-email>}"
    uid="$(find_uid "$username")"
    [[ -n "$uid" ]] || { echo "user not found: $username" >&2; exit 1; }
    ensure_invest_role "$uid"
    echo "granted invest-user to user=$username"
    ;;
  list)
    kc get users -r "$realm" --fields username,email,enabled --format csv --noquotes
    ;;
  disable)
    username="${2:?usage: disable <username>}"
    uid="$(find_uid "$username")"
    [[ -n "$uid" ]] || { echo "user not found: $username" >&2; exit 1; }
    kc update "users/$uid" -r "$realm" -s enabled=false >/dev/null
    echo "disabled user=$username"
    ;;
  reset-password)
    username="${2:?usage: reset-password <username>}"
    uid="$(find_uid "$username")"
    [[ -n "$uid" ]] || { echo "user not found: $username" >&2; exit 1; }
    password="$(gen_password)"
    kc set-password -r "$realm" --userid "$uid" --new-password "$password" --temporary=true >/dev/null
    kc update "users/$uid" -r "$realm" -s 'requiredActions=["UPDATE_PASSWORD"]' >/dev/null
    echo "reset user=$username temporaryPassword=$password"
    ;;
  *)
    echo "usage: $0 create|disable|reset-password <username> ..." >&2
    exit 2
    ;;
esac
