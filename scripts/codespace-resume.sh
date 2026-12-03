#!/usr/bin/env bash
#
# Codespaces 停止再启动后的一键恢复。
#
# Codespaces 停止时容器会被销毁，只有 /workspaces 可靠保留，所以以下三样会丢：
#   1. 用 dpkg/apt 装的 cloudflared（在 /usr/local/bin，容器内）
#   2. docker 里跑的容器（postgres/keycloak/app/kafka/redis、cloudflared）
#   3. ~/.cloudflared 里的东西（token 模式本来就不需要）
# 不会丢（在 /workspaces 或 Cloudflare 侧）：
#   .env、docker 数据卷、Cloudflare 后台的隧道与 Routes/Public application 配置
#
# 用法：
#   ./scripts/codespace-resume.sh                 # 恢复依赖栈，打印隧道启动命令
#   ./scripts/codespace-resume.sh --public        # 恢复并把 KC_HOSTNAME/issuer 设为公网域名
#   ./scripts/codespace-resume.sh --tunnel        # 恢复后直接前台跑隧道
#   ./scripts/codespace-resume.sh --public --tunnel
#   ./scripts/codespace-resume.sh --no-kafka --no-redis      # 少起这两个服务
#
# 默认起 kafka 与 redis（app 启动依赖 kafka，健康检查依赖 redis）。
#
# 详见 docs/ops/cloudflare-tunnel.md §12
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

USE_PUBLIC=0
RUN_TUNNEL=0
NO_KAFKA=0
NO_REDIS=0
PROFILES=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --public)     USE_PUBLIC=1 ;;
    --tunnel)     RUN_TUNNEL=1 ;;
    --no-kafka)   NO_KAFKA=1 ;;
    --no-redis)   NO_REDIS=1 ;;
    --with-kafka) PROFILES+=("kafka") ;;   # 兼容旧写法，kafka 已默认启用
    --with-redis) PROFILES+=("redis") ;;   # 兼容旧写法，redis 已默认启用
    # 打印文件头的注释块，遇到第一行非注释就停（比写死行号稳）
    -h|--help)    awk 'NR>1 { if (/^#/) { sub(/^# ?/,""); print; next } exit }' "$0"; exit 0 ;;
    *)            echo "未知参数：$1（用 --help 查看）" >&2; exit 1 ;;
  esac
  shift
done

log()  { printf '\033[1;34m[resume]\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m[ok]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[warn]\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; exit 1; }

env_value() {
  grep -E "^[[:space:]]*$1=" .env 2>/dev/null | tail -1 | cut -d= -f2- | tr -d '"'"'"'' || true
}

# ---------- 1. docker daemon ----------
log "等待 docker daemon ..."
for i in $(seq 1 30); do
  if docker info >/dev/null 2>&1; then
    ok "docker daemon 就绪"
    break
  fi
  [[ $i -eq 30 ]] && die "docker daemon 60 秒内没起来。docker-in-docker 启动较慢，稍等再重跑本脚本。"
  sleep 2
done

# ---------- 2. cloudflared ----------
if command -v cloudflared >/dev/null 2>&1; then
  ok "cloudflared 已存在：$(cloudflared --version)"
else
  warn "cloudflared 不在了（容器重建导致），重新安装 ..."
  bash "${REPO_ROOT}/scripts/cloudflare-tunnel.sh" install-cloudflared
fi

# ---------- 3. token ----------
TOKEN_PRESENT=0
if grep -qE '^[[:space:]]*CLOUDFLARE_TUNNEL_TOKEN=.+' .env 2>/dev/null; then
  TOKEN_PRESENT=1
fi

# ---------- 4. 起依赖栈 ----------
# kafka 与 redis 默认都起，原因不同：
#   kafka：app 的 KAFKA_BOOTSTRAP_SERVERS 默认 kafka:9092，不起会以
#          "No resolvable bootstrap urls given in bootstrap.servers" 崩溃重启。
#   redis：/actuator/health 里有 redis 健康指标，redis 不通 → 整体 503 DOWN，
#          docker 健康检查随之失败（容器显示 unhealthy）。
# 只有显式 --no-kafka / --no-redis 才跳过。
INGRESS_MODE="$(env_value APP_ALERT_INGRESS_MODE)"
INGRESS_MODE="${INGRESS_MODE:-kafka}"

COMPOSE_ARGS=(-f docker-compose.yml)
# --public：KC_HOSTNAME 与 app 的 issuer 都从 KEYCLOAK_PUBLIC_URL 派生
[[ "${USE_PUBLIC}" -eq 1 ]] && export KEYCLOAK_PUBLIC_URL="https://auth.kevivian.com"

SERVICES=(postgres keycloak app)
[[ "${NO_KAFKA}" -eq 0 ]] && SERVICES+=(kafka kafka-init)
[[ "${NO_REDIS}" -eq 0 ]] && SERVICES+=(redis)

log "启动容器（ingress.mode=${INGRESS_MODE}，KEYCLOAK_PUBLIC_URL=${KEYCLOAK_PUBLIC_URL:-http://localhost:${KEYCLOAK_HOST_PORT:-8081}}）：docker compose ${COMPOSE_ARGS[*]} up -d ${SERVICES[*]}"
docker compose "${COMPOSE_ARGS[@]}" up -d "${SERVICES[@]}"

# ---------- 5. 等待并自检 ----------
KC_PORT="$(env_value KEYCLOAK_HOST_PORT)"
KC_PORT="${KC_PORT:-8081}"

log "等待 app 与 keycloak 就绪（最长 180s）..."
app_ok=0
kc_ok=0
for i in $(seq 1 45); do
  if [[ "${app_ok}" -eq 0 ]] && curl -fsS -o /dev/null --max-time 3 \
       http://127.0.0.1:8080/actuator/health 2>/dev/null; then
    app_ok=1
  fi
  if [[ "${kc_ok}" -eq 0 ]] && curl -fsS -o /dev/null --max-time 3 \
       "http://127.0.0.1:${KC_PORT}/realms/triagedeck/.well-known/openid-configuration" 2>/dev/null; then
    kc_ok=1
  fi
  [[ "${app_ok}" -eq 1 && "${kc_ok}" -eq 1 ]] && break
  sleep 4
done

docker compose "${COMPOSE_ARGS[@]}" ps --format 'table {{.Service}}\t{{.Status}}'

if [[ "${app_ok}" -eq 1 ]]; then
  ok "app 健康检查通过：http://127.0.0.1:8080/actuator/health"
else
  warn "app 未就绪。常见原因：Kafka 没起（用 --no-kafka 起过？）或端口被占。"
  warn "  排查：docker compose logs app --tail 50"
fi

if [[ "${kc_ok}" -eq 1 ]]; then
  ok "keycloak 可达：http://127.0.0.1:${KC_PORT}"
else
  warn "keycloak 不可达（127.0.0.1:${KC_PORT}）。确认 .env 的 KEYCLOAK_HOST_PORT 与实际映射一致。"
fi

# ---------- 6. 隧道 ----------
if [[ "${RUN_TUNNEL}" -eq 1 ]]; then
  [[ "${TOKEN_PRESENT}" -eq 1 ]] || die ".env 里没有 CLOUDFLARE_TUNNEL_TOKEN。
  到 Zero Trust -> Networks -> Tunnels -> triagedeck 复制 token，然后：
    printf 'CLOUDFLARE_TUNNEL_TOKEN=%s\\n' '<token>' >> .env
  再重跑本脚本。"
  log "启动隧道（--network host），Ctrl-C 停止"
  exec bash "${REPO_ROOT}/scripts/cloudflare-tunnel.sh" docker-run
fi

cat <<EOF

────────────────────────────────────────────────────────────────────
容器已恢复。Cloudflare 后台的隧道与 Routes 配置是持久的，不用重做。

启动隧道：
  ./scripts/cloudflare-tunnel.sh docker-run

验证（另开终端）：
  ./scripts/cloudflare-tunnel.sh status
  curl -sS https://app.kevivian.com/actuator/health

EOF

if [[ "${TOKEN_PRESENT}" -eq 0 ]]; then
  warn ".env 里没有 CLOUDFLARE_TUNNEL_TOKEN，隧道起不来。"
  warn "到 Zero Trust -> Networks -> Tunnels -> triagedeck 复制 token，然后写入 .env。"
fi

if [[ "${USE_PUBLIC}" -eq 0 ]]; then
  cat <<'EOF'
提示：这次没带 --public，app/keycloak 仍用 localhost 地址（KEYCLOAK_PUBLIC_URL 默认）。
     要测公网登录，重跑：./scripts/codespace-resume.sh --public
EOF
fi
