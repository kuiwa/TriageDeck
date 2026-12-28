#!/usr/bin/env bash
# 投资助手备用账号管理脚本（ADR-0143）：应用内管理页不可用时，用 kcadm 创建/停用/重置 invest 用户。
# 用法：
#   ./scripts/invest-users.sh create <username> [email] [displayName]
#   ./scripts/invest-users.sh disable <username>
#   ./scripts/invest-users.sh reset-password <username>
# 前置：keycloak 容器运行、.env 有 KEYCLOAK_ADMIN_PASSWORD。
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

compose_args=(-f docker-compose.yml)
if [[ "${TD_COMPOSE:-}" == "server" ]]; then
  compose_args+=(-f compose.server.yml)
fi
kc() {
  docker compose "${compose_args[@]}" exec -T keycloak /opt/keycloak/bin/kcadm.sh "$@"
}
realm="${KEYCLOAK_REALM:-triagedeck}"
kc config credentials --server http://localhost:8080 --realm master --user admin \
  --password "${KEYCLOAK_ADMIN_PASSWORD:?KEYCLOAK_ADMIN_PASSWORD is required}" >/dev/null

gen_password() {
  # 生成满足复杂度的一次性临时密码
  LC_ALL=C tr -dc 'A-Za-z2-9' </dev/urandom | head -c 12 | sed 's/^/Td#/;s/$/#9/' || true
}

find_uid() {
  local username="$1"
  kc get users -r "$realm" -q username="$username" --fields id --format csv --noquotes | tail -n 1 | tr -d '[:space:]'
}

action="${1:-}"
case "$action" in
  create)
    username="${2:?usage: create <username> [email] [displayName]}"
    email="${3:-${username}@triagedeck.local}"
    display="${4:-$username}"
    password="$(gen_password)"
    if [[ -n "$(find_uid "$username")" ]]; then echo "user already exists: $username" >&2; exit 1; fi
    kc create users -r "$realm" -s username="$username" -s enabled=true -s email="$email" \
      -s firstName="$display" -s lastName="" -s emailVerified=true \
      -s 'requiredActions=["UPDATE_PASSWORD"]' >/dev/null
    uid="$(find_uid "$username")"
    kc set-password -r "$realm" --userid "$uid" --new-password "$password" --temporary=true >/dev/null
    kc add-roles -r "$realm" --uid "$uid" --rolename invest-user >/dev/null
    echo "created user=$username email=$email role=invest-user temporaryPassword=$password"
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
