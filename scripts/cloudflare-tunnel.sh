#!/usr/bin/env bash
#
# 创建并连接 Cloudflare Tunnel，把本机服务发布到 kevivian.com 子域。
# 无需公网 IP、无需开放任何入站端口。
#
# 两种模式：
#   A. 本地托管（默认）：需要 cert.pem + 本地 config.yml，命令 setup/run。
#      只在能用浏览器完成 `cloudflared tunnel login` 的机器上可行。
#   B. Token 模式：隧道在 Zero Trust 后台创建，ingress 与 DNS 也在后台配，
#      本机只跑 `cloudflared tunnel run`。Codespaces / 无浏览器环境只能用这个。
#
#   app.kevivian.com   -> http://127.0.0.1:8080   （TriageDeck app）
#   auth.kevivian.com  -> Keycloak（默认 127.0.0.1:$KEYCLOAK_HOST_PORT）
#
# 用法：
#   ./scripts/cloudflare-tunnel.sh install-cloudflared  # 没装 cloudflared 时先跑这个（含 Codespaces）
#   ./scripts/cloudflare-tunnel.sh setup            # [模式A] 登录 + 建隧道 + 写配置 + 建 DNS
#   ./scripts/cloudflare-tunnel.sh run              # [模式A] 前台运行隧道
#   ./scripts/cloudflare-tunnel.sh install-service  # [A/B 通用] Linux systemd 常驻（需要 sudo）
#   ./scripts/cloudflare-tunnel.sh token-run        # [模式B] 用 CLOUDFLARE_TUNNEL_TOKEN 前台运行
#   ./scripts/cloudflare-tunnel.sh docker-run       # [模式B] 在 Docker 里跑（已加 --network host）
#   ./scripts/cloudflare-tunnel.sh status           # 查看隧道与公网可达性
#   ./scripts/cloudflare-tunnel.sh keycloak-uris    # 给 SPA 客户端补公网回跳地址（幂等）
#   ./scripts/cloudflare-tunnel.sh dns              # [模式A] 只补/修 DNS 记录
#   ./scripts/cloudflare-tunnel.sh print-config     # [模式A] 打印生成的 config.yml
#   ./scripts/cloudflare-tunnel.sh teardown         # [模式A] 删除隧道（DNS 需后台手删）
#
# 可选环境变量（也可写在仓库根的 .env 里，脚本会自动读取）：
#   CF_DOMAIN=kevivian.com
#   CF_APP_HOST=app.kevivian.com
#   CF_AUTH_HOST=auth.kevivian.com
#   CF_TUNNEL_NAME=triagedeck
#   CF_APP_ORIGIN=http://127.0.0.1:8080
#   CF_AUTH_ORIGIN=http://127.0.0.1:8082      # 留空则用 KEYCLOAK_HOST_PORT
#   CLOUDFLARE_TUNNEL_TOKEN=...               # 模式B 必需
#   CLOUDFLARED_HOME=~/.cloudflared
#
# 详细方案见 docs/ops/cloudflare-tunnel.md
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# 只从 .env 取脚本真正用到的键，不整份 source，避免把无关口令带进子进程环境。
# 显式环境变量优先（已在环境中则不覆盖）。
load_env_key() {
  local key="$1" line
  [[ -n "${!key:-}" ]] && return 0
  [[ -f "${REPO_ROOT}/.env" ]] || return 0
  line="$(grep -E "^[[:space:]]*${key}=" "${REPO_ROOT}/.env" | tail -n 1 || true)"
  [[ -n "${line}" ]] || return 0
  line="${line#*=}"
  line="${line%\"}"; line="${line#\"}"
  line="${line%\'}"; line="${line#\'}"
  printf -v "${key}" '%s' "${line}"
  export "${key?}"
}

load_env_key KEYCLOAK_HOST_PORT
load_env_key CLOUDFLARE_TUNNEL_TOKEN
load_env_key KEYCLOAK_ADMIN_PASSWORD

DOMAIN="${CF_DOMAIN:-kevivian.com}"
APP_HOST="${CF_APP_HOST:-app.${DOMAIN}}"
AUTH_HOST="${CF_AUTH_HOST:-auth.${DOMAIN}}"
TUNNEL_NAME="${CF_TUNNEL_NAME:-triagedeck}"
APP_ORIGIN="${CF_APP_ORIGIN:-http://127.0.0.1:8080}"
AUTH_ORIGIN="${CF_AUTH_ORIGIN:-http://127.0.0.1:${KEYCLOAK_HOST_PORT:-8081}}"
CF_HOME="${CLOUDFLARED_HOME:-${HOME}/.cloudflared}"
CONFIG_FILE="${CF_HOME}/config.yml"
TUNNEL_TOKEN="${CLOUDFLARE_TUNNEL_TOKEN:-}"
TUNNEL_ID=""
KEYCLOAK_REALM="${CF_KEYCLOAK_REALM:-triagedeck}"
SPA_CLIENT_ID="${CF_SPA_CLIENT_ID:-triagedeck-spa}"

log()  { printf '\033[1;34m[cloudflared]\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m[ok]\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[warn]\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; exit 1; }

usage() {
  sed -n '2,37p' "$0" | sed 's/^# \{0,1\}//'
}

require_cloudflared() {
  command -v cloudflared >/dev/null 2>&1 || die "未找到 cloudflared。
  安装方式（三选一）：
    macOS:          brew install cloudflared
    Debian/Ubuntu:  https://pkg.cloudflare.com/ 按官方说明添加源后 apt install cloudflared
    Docker:         docker run cloudflare/cloudflared:latest --version
  本机（Debian 系含 Codespaces）也可以直接：$0 install-cloudflared"
}

# 非交互 sudo 探测：需要密码时直接失败，避免静默挂起。
require_passwordless_sudo() {
  if sudo -n true 2>/dev/null; then
    return 0
  fi
  die "当前用户没有免密 sudo 权限，无法非交互安装，脚本已停止（不会等待密码输入）。
  任选其一后重试：
    1) 手动安装：sudo dpkg -i /tmp/cloudflared-<arch>.deb
    2) 为当前用户配置 NOPASSWD 的 sudoers 规则
    3) 改用 token-run / docker-run（这两种模式无需安装 cloudflared）"
}

# 下载 cloudflared deb：显示进度条，过慢或失败时自动回退镜像源。
#   CF_CLOUDFLARED_MIRROR      镜像前缀（默认 https://ghfast.top/，置空则只用官方源）
#   CF_DOWNLOAD_TIMEOUT        单源最长耗时秒数（默认 300）
#   CF_DOWNLOAD_MIN_SPEED      低速判定阈值，单位 B/s（默认 51200）
download_cloudflared_deb() {
  local url="$1" dest="$2"
  local timeout="${CF_DOWNLOAD_TIMEOUT:-300}"
  local min_speed="${CF_DOWNLOAD_MIN_SPEED:-51200}"
  local mirror="${CF_CLOUDFLARED_MIRROR-https://ghfast.top/}"
  local sources=() src

  sources+=("${url}")
  [[ -n "${mirror}" ]] && sources+=("${mirror}${url}")

  for src in "${sources[@]}"; do
    log "下载源：${src}"
    log "约 19MB，下方为实时进度；低于 $((min_speed / 1024))KB/s 持续 20s 或超过 ${timeout}s 会自动换源"
    if curl -fL --progress-bar \
        --connect-timeout 15 \
        --retry 1 --retry-delay 3 \
        --speed-limit "${min_speed}" --speed-time 20 \
        --max-time "${timeout}" \
        -o "${dest}" "${src}"; then
      if [[ -s "${dest}" ]]; then
        ok "下载完成：$(du -h "${dest}" | cut -f1)"
        return 0
      fi
      warn "下载产物为空，换下一个源"
    else
      warn "该源失败、过慢或超时，换下一个源"
    fi
    rm -f "${dest}"
  done
  return 1
}

# Codespaces / dev container 重建后 cloudflared 会丢，用这个命令装回来。
cmd_install_cloudflared() {
  if command -v cloudflared >/dev/null 2>&1; then
    ok "已安装：$(cloudflared --version)"
    return 0
  fi
  case "$(uname -s)" in
    Linux)
      local arch deb url
      arch="$(dpkg --print-architecture 2>/dev/null || echo amd64)"
      deb="/tmp/cloudflared-${arch}.deb"
      url="https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-linux-${arch}.deb"
      log "准备安装 cloudflared（${arch}）..."
      require_passwordless_sudo
      rm -f "${deb}"
      download_cloudflared_deb "${url}" "${deb}" || \
        die "cloudflared 下载失败。可用 CF_CLOUDFLARED_MIRROR 指定镜像前缀（当前：${CF_CLOUDFLARED_MIRROR-https://ghfast.top/}），或手动下载后放到 ${deb} 再重跑本步骤。"
      log "安装（sudo -n dpkg -i）..."
      if ! sudo -n dpkg -i "${deb}"; then
        die "dpkg 安装失败，安装包保留在 ${deb} 便于排查。"
      fi
      hash -r 2>/dev/null || true
      command -v cloudflared >/dev/null 2>&1 || \
        die "安装返回成功但 PATH 中找不到 cloudflared，请检查 /usr/local/bin 与 /usr/bin。"
      ok "已安装：$(cloudflared --version 2>&1 | head -n1)"
      rm -f "${deb}"
      ;;
    Darwin)
      log "macOS 用 Homebrew 安装 ..."
      brew install cloudflared
      ok "已安装：$(cloudflared --version)"
      ;;
    *)
      die "不支持的系统：$(uname -s)，请参考 https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/"
      ;;
  esac
}

# cloudflared tunnel list 的表格列：ID NAME CREATED CONNECTIONS
lookup_tunnel_id() {
  cloudflared tunnel list 2>/dev/null | awk -v n="${TUNNEL_NAME}" 'NR > 1 && $2 == n { print $1; exit }'
}

# 无图形界面 / 远程容器的判断：这些环境里 `tunnel login` 一定卡住，
# 因为它的回调地址指向 localhost，而浏览器在另一台机器上。
is_browserless() {
  [[ -n "${CODESPACES:-}" || -n "${REMOTE_CONTAINERS:-}" || -n "${CI:-}" ]] && return 0
  [[ "$(uname -s)" == "Linux" && -z "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ]] && return 0
  return 1
}

ensure_login() {
  if [[ ! -f "${CF_HOME}/cert.pem" ]]; then
    if is_browserless; then
      die "当前环境没有浏览器（CODESPACES=${CODESPACES:-未设置}），\`tunnel login\` 会一直卡在等回调。
  这种环境只能用 Token 模式：
    1. 浏览器打开 https://one.dash.cloudflare.com -> Networks -> Tunnels -> Create a tunnel
       选 Cloudflared，名字 ${TUNNEL_NAME}，复制 token
    2. 加两条 Public application 路由（Routes -> Public application，旧版叫 Public Hostname）：
       ${APP_HOST} -> HTTP://127.0.0.1:8080
       ${AUTH_HOST} -> ${AUTH_ORIGIN}
    3. 终端：printf 'CLOUDFLARE_TUNNEL_TOKEN=%s\\n' '<token>' >> .env
             $0 token-run"
    fi
    log "首次运行需要授权 Cloudflare 账号，并选择 ${DOMAIN} 所在的 zone。"
    log "即将打开浏览器；无图形环境时请先在本机执行 cloudflared tunnel login。"
    cloudflared tunnel login
  fi
  [[ -f "${CF_HOME}/cert.pem" ]] || die "登录未完成：缺少 ${CF_HOME}/cert.pem"
}

ensure_tunnel() {
  TUNNEL_ID="$(lookup_tunnel_id || true)"
  if [[ -z "${TUNNEL_ID}" ]]; then
    log "创建隧道 ${TUNNEL_NAME} ..."
    cloudflared tunnel create "${TUNNEL_NAME}"
    TUNNEL_ID="$(lookup_tunnel_id || true)"
  else
    log "复用已存在的隧道 ${TUNNEL_NAME} (${TUNNEL_ID})"
  fi
  [[ -n "${TUNNEL_ID}" ]] || die "创建后仍找不到隧道 ${TUNNEL_NAME}"
  [[ -f "${CF_HOME}/${TUNNEL_ID}.json" ]] || die \
    "缺少凭证文件 ${CF_HOME}/${TUNNEL_ID}.json（可能被删除）。请先 cloudflared tunnel delete ${TUNNEL_NAME} 再重跑 setup。"
}

write_config() {
  mkdir -p "${CF_HOME}"
  cat > "${CONFIG_FILE}" <<EOF
# 由 scripts/cloudflare-tunnel.sh 生成，位于 ${CF_HOME}（仓库外，不要提交）
# 公网主机名 -> 本机 origin。cloudflared 只建立出站连接，不需要开放入站端口。
tunnel: ${TUNNEL_ID}
credentials-file: ${CF_HOME}/${TUNNEL_ID}.json

ingress:
  - hostname: ${APP_HOST}
    service: ${APP_ORIGIN}
    originRequest:
      connectTimeout: 30s
  - hostname: ${AUTH_HOST}
    service: ${AUTH_ORIGIN}
    originRequest:
      connectTimeout: 30s
  # 未匹配的主机名一律 404，避免误把内网服务透出去
  - service: http_status:404
EOF
  chmod 600 "${CONFIG_FILE}"
  ok "配置已写入 ${CONFIG_FILE}"
}

route_dns() {
  local host out
  for host in "${APP_HOST}" "${AUTH_HOST}"; do
    out="$(mktemp)"
    if cloudflared tunnel route dns "${TUNNEL_NAME}" "${host}" >"${out}" 2>&1; then
      ok "DNS 已指向隧道：${host} -> ${TUNNEL_ID}.cfargotunnel.com"
    elif grep -qiE 'already exists|already configured|already points' "${out}"; then
      warn "${host} 已有 DNS 记录，已跳过。若它指向旧隧道，请在 Cloudflare 后台删除后重跑 dns。"
    else
      cat "${out}" >&2
      rm -f "${out}"
      die "为 ${host} 创建 DNS 失败。若该主机名下已有 A/AAAA/CNAME 记录，请先在 Cloudflare 后台删除。"
    fi
    rm -f "${out}"
  done
}

preflight() {
  if curl -fsS -o /dev/null --max-time 3 "${APP_ORIGIN}/actuator/health"; then
    ok "app 可达：${APP_ORIGIN}"
  else
    warn "app 暂不可达 ${APP_ORIGIN}。隧道起来后会返回 502，请先 docker compose up -d app。"
  fi
  if curl -fsS -o /dev/null --max-time 3 "${AUTH_ORIGIN}/realms/triagedeck/.well-known/openid-configuration"; then
    ok "keycloak 可达：${AUTH_ORIGIN}"
  else
    warn "keycloak 暂不可达 ${AUTH_ORIGIN}。端口不是 8081 时用 KEYCLOAK_HOST_PORT 或 CF_AUTH_ORIGIN 指定。"
  fi
}

# 用 DNS-over-HTTPS 判断主机名是否已被占用（NXDOMAIN 的响应里没有 "Answer" 键）。
# 只能判断「有没有」，判断不了「指向哪里」——被 Cloudflare 代理时 CNAME 会被展平成 A 记录，
# 所以没法区分「旧静态站」和「已经在用的隧道记录」。
#
# 两种模式的期望完全不同：
#   setup（模式 A）：记录已存在 → `cloudflared tunnel route dns` 会失败，必须先删，所以警告。
#   token（模式 B）：记录由后台 Routes 自动创建，**存在才是正常的**，不存在反而说明还没配路由。
check_hostname_conflict() {
  local mode="${1:-setup}" host answer
  for host in "${APP_HOST}" "${AUTH_HOST}"; do
    answer="$(curl -sS --max-time 5 -H 'accept: application/dns-json' \
      "https://cloudflare-dns.com/dns-query?name=${host}&type=A" 2>/dev/null || true)"
    if [[ -z "${answer}" ]]; then
      warn "${host} DNS 预检失败（无网络或 DoH 不可用），跳过检查"
      continue
    fi

    if [[ "${mode}" == "token" ]]; then
      if [[ "${answer}" == *'"Answer"'* ]]; then
        ok "${host} 已有 DNS 记录（由后台 Routes 管理，正常）"
      else
        warn "${host} 还没有 DNS 记录 —— 说明 Routes -> Public application 里没加这条。"
        warn "  到 Zero Trust -> Networks -> Tunnels -> ${TUNNEL_NAME} -> Routes 添加："
        warn "    ${host} -> HTTP://127.0.0.1:8080 (app) / HTTP://127.0.0.1:${AUTH_ORIGIN##*:} (auth)"
      fi
    else
      if [[ "${answer}" == *'"Answer"'* ]]; then
        warn "${host} 已有 DNS 记录（可能指向别的站点，例如旧的静态托管）。"
        warn "  - 想替换成隧道：先到 Cloudflare -> DNS 删除该记录，再继续。"
        warn "  - 想保留旧站点：换子域，例如 CF_APP_HOST=deck.${DOMAIN} $0 setup"
      else
        ok "${host} 暂无 DNS 记录，可以安全创建"
      fi
    fi
  done
}

print_next_steps() {
  cat <<EOF

────────────────────────────────────────────────────────────────────
隧道已就绪：${TUNNEL_NAME} (${TUNNEL_ID})
  https://${APP_HOST}  ->  ${APP_ORIGIN}
  https://${AUTH_HOST}  ->  ${AUTH_ORIGIN}
────────────────────────────────────────────────────────────────────

下一步 1：让 Origin 走公网地址（否则登录会 401 循环）
  公网地址由 .env 的 KEYCLOAK_PUBLIC_URL 决定，设好后重建 keycloak 与 app：
    echo 'KEYCLOAK_PUBLIC_URL=https://${AUTH_HOST}' >> .env
    docker compose up -d keycloak app

下一步 2：在 Keycloak 给 SPA 客户端加公网回跳地址
  直接跑（幂等，失败再手工改 Admin Console）：
    $0 keycloak-uris
  手工位置：Clients -> triagedeck-spa
    Valid redirect URIs:  https://${APP_HOST}/callback
    Web origins:          https://${APP_HOST}
    Advanced -> post logout redirect: https://${APP_HOST}/*

下一步 3：启动隧道
  前台：  $0 run
  常驻：  $0 install-service      (Linux/systemd)
          macOS 用 launchd 或 brew services，见文档 §6

下一步 4：验证
  curl -sS https://${APP_HOST}/actuator/health
  curl -sS https://${AUTH_HOST}/realms/triagedeck/.well-known/openid-configuration | head -c 200

EOF
}

cmd_setup() {
  require_cloudflared
  preflight
  check_hostname_conflict
  ensure_login
  ensure_tunnel
  write_config
  log "校验 ingress 配置 ..."
  cloudflared --config "${CONFIG_FILE}" tunnel ingress validate
  route_dns
  print_next_steps
}

cmd_run() {
  require_cloudflared
  [[ -f "${CONFIG_FILE}" ]] || die "缺少 ${CONFIG_FILE}，请先运行 $0 setup"
  log "前台运行隧道，Ctrl-C 停止；生产环境请用 install-service 常驻。"
  exec cloudflared --config "${CONFIG_FILE}" --no-autoupdate tunnel run
}

# ---------- 模式 B：Token（Zero Trust 后台托管 ingress/DNS） ----------
# 隧道 token 是 base64(JSON)，解码后含 a(account tag) / t(tunnel id) / s(secret)。
# 最容易犯的错：把 Tunnel ID（36 位 UUID）当成 token 复制进来 —— 后台在两处分别展示，
# 都很像「一串标识」。cloudflared 只会回一句 "Provided Tunnel token is not valid."，
# 完全看不出问题在哪，所以这里提前判断。
validate_token_format() {
  local tok="$1"
  if [[ "${tok}" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]; then
    die "CLOUDFLARE_TUNNEL_TOKEN 填的是 Tunnel ID，不是 token。
  Tunnel ID = ${tok}（这个值会出现在 token 解码后的 t 字段里，但本身不能用来连接）

  正确的 token 形如 eyJhIjoi...，长度约 150–200 字符。
  获取位置：Zero Trust -> Networks -> Tunnels -> 点隧道 ${TUNNEL_NAME}
           -> Configure（或安装说明页）-> 复制 --token 后面那一整串

  修正 .env 后重跑：$0 docker-run"
  fi

  if [[ "${tok}" != eyJ* ]]; then
    die "CLOUDFLARE_TUNNEL_TOKEN 格式不对：应以 eyJ 开头。
  当前值长度 ${#tok}，开头是 '${tok:0:12}...'
  正确 token 形如 eyJhIjoi...（base64 的 JSON，约 150–200 字符）。"
  fi

  if (( ${#tok} < 100 )); then
    die "CLOUDFLARE_TUNNEL_TOKEN 太短（${#tok} 字符），可能复制时被截断。
  完整 token 约 150–200 字符，以 eyJ 开头。"
  fi

  # 解码确认含 t / s 字段；没有 python3 就跳过这一步，不因缺工具阻断
  if command -v python3 >/dev/null 2>&1; then
    python3 - "${tok}" <<'PY' || die "CLOUDFLARE_TUNNEL_TOKEN 无法解码为含 tunnel id/secret 的 JSON，可能复制不完整。"
import base64, json, sys
tok = sys.argv[1]
try:
    payload = json.loads(base64.urlsafe_b64decode(tok + "=" * (-len(tok) % 4)))
except Exception:
    sys.exit(1)
sys.exit(0 if ("t" in payload and "s" in payload) else 1)
PY
  fi
}

require_token() {
  [[ -n "${TUNNEL_TOKEN}" ]] || die "缺少隧道 Token。
  到 Zero Trust -> Networks -> Tunnels -> Create a tunnel (Cloudflared) 创建后复制 token，
  写入仓库根 .env（已 gitignore）：
    CLOUDFLARE_TUNNEL_TOKEN=eyJ...
  不要贴到聊天里，也不要提交到仓库。"
  validate_token_format "${TUNNEL_TOKEN}"
}

require_docker() {
  command -v docker >/dev/null 2>&1 || die "未找到 docker CLI。"
  docker info >/dev/null 2>&1 || die "docker daemon 不可用。"
}

# Cloudflare 后台给的示例是 `docker run cloudflare/cloudflared ...`，跑在默认 bridge 网络上。
# 这样 `localhost:8080` 指向 cloudflared 容器自己 → 必然 502。
# 这里统一加上 --network host，让它和宿主机共享 netns，localhost 才是真的本机。
cmd_docker_run() {
  require_docker
  require_token
  preflight
  check_hostname_conflict token
  cat <<EOF

用 Docker 运行（已修正网络模式）：
  --network host   让容器共享宿主机 netns，${APP_ORIGIN} / ${AUTH_ORIGIN} 才能真正可达
  不加 --network host 时，容器内的 localhost 指向容器自己 → 公网必然 502

token 通过 -e TUNNEL_TOKEN 传入，不出现在 docker run 的 argv 里。

EOF
  log "启动 cloudflared，Ctrl-C 停止。"
  # -e TUNNEL_TOKEN 从当前环境取值，所以必须先 export，否则传进去是空串
  export TUNNEL_TOKEN
  exec docker run --rm \
    --name "cloudflared-${TUNNEL_NAME}" \
    --network host \
    -e TUNNEL_TOKEN \
    cloudflare/cloudflared:latest \
    tunnel --no-autoupdate run
}

cmd_token_run() {
  require_cloudflared
  require_token
  preflight
  check_hostname_conflict token
  cat <<EOF

Token 模式：ingress 与 DNS 由 Zero Trust 后台下发，本机不读 config.yml。
确认后台 Routes -> Public application 已按下面填好（Service 用「容器宿主机侧端口」）：
  ${APP_HOST}   -> HTTP://127.0.0.1:8080
  ${AUTH_HOST}  -> HTTP://${AUTH_ORIGIN#http://}

若登录会 401 循环，说明应用侧还没改成公网地址，见 docs/ops/cloudflare-tunnel.md §5。

EOF
  log "前台运行，Ctrl-C 停止；常驻请用 $0 install-service"
  # token 走环境变量，不出现在 argv / ps / systemd 日志里
  export TUNNEL_TOKEN
  exec cloudflared tunnel --no-autoupdate run
}

cmd_status() {
  require_cloudflared
  if [[ -n "${TUNNEL_TOKEN}" ]]; then
    log "Token 模式：本机没有 cert.pem，隧道连接数请到 Zero Trust 后台查看。"
    if pgrep -f 'cloudflared.*tunnel run' >/dev/null 2>&1; then
      ok "本机有 cloudflared tunnel run 进程"
    else
      warn "本机未发现运行中的 cloudflared 进程（$0 token-run 或 install-service）"
    fi
  elif [[ ! -f "${CF_HOME}/cert.pem" ]]; then
    warn "既没有 CLOUDFLARE_TUNNEL_TOKEN，也没有 ${CF_HOME}/cert.pem。"
    warn "Codespaces / 无浏览器环境请用 Token 模式：把 token 写进 .env 后跑 $0 token-run"
    warn "有浏览器的机器请跑 $0 setup"
  else
    TUNNEL_ID="$(lookup_tunnel_id || true)"
    [[ -n "${TUNNEL_ID}" ]] || die "隧道 ${TUNNEL_NAME} 不存在，请先运行 $0 setup"
    log "隧道 ${TUNNEL_NAME} = ${TUNNEL_ID}"
    cloudflared tunnel info "${TUNNEL_NAME}" || true
    if pgrep -f 'cloudflared.*tunnel run' >/dev/null 2>&1; then
      ok "本机有 cloudflared tunnel run 进程"
    else
      warn "本机未发现运行中的 cloudflared 进程"
    fi
  fi

  local host code
  for host in "${APP_HOST}" "${AUTH_HOST}"; do
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 8 "https://${host}/" || true)"
    log "https://${host}/ -> HTTP ${code:-000}"
  done
}

cmd_dns() {
  require_cloudflared
  ensure_login
  TUNNEL_ID="$(lookup_tunnel_id || true)"
  [[ -n "${TUNNEL_ID}" ]] || die "隧道 ${TUNNEL_NAME} 不存在，请先运行 $0 setup"
  route_dns
}

# ---------- Keycloak：给 SPA 客户端补公网回跳地址 ----------
# realm 只在首次 --import-realm 时读 realm-export.json，之后改 JSON 不会生效，
# 必须改数据库里的客户端。这里用容器自带的 kcadm.sh，幂等：已有就不重复加。
cmd_keycloak_public_uris() {
  require_docker
  [[ -n "${KEYCLOAK_ADMIN_PASSWORD:-}" ]] || die ".env 里没有 KEYCLOAK_ADMIN_PASSWORD，无法登录 Admin API。"

  local kc=(docker compose --project-directory "${REPO_ROOT}" -f "${REPO_ROOT}/docker-compose.yml" exec -T keycloak /opt/keycloak/bin/kcadm.sh)

  log "登录 Keycloak Admin（容器内 ${KEYCLOAK_REALM} / master）..."
  "${kc[@]}" config credentials --server http://localhost:8080 --realm master \
    --user admin --password "${KEYCLOAK_ADMIN_PASSWORD}" >/dev/null 2>&1 \
    || die "kcadm 登录失败。确认 keycloak 容器在跑、KEYCLOAK_ADMIN_PASSWORD 与 .env 一致。"

  local current
  current="$("${kc[@]}" get clients -r "${KEYCLOAK_REALM}" -q clientId="${SPA_CLIENT_ID}" 2>/dev/null || true)"
  [[ -n "${current}" && "${current}" != "[]" ]] || die "realm ${KEYCLOAK_REALM} 里找不到客户端 ${SPA_CLIENT_ID}。"

  local id patch_file changed
  patch_file="$(mktemp)"
  read -r id changed < <(printf '%s' "${current}" | python3 -c '
import json, sys
host, out = sys.argv[1], sys.argv[2]
client = json.load(sys.stdin)[0]
callback = f"https://{host}/callback"
origin = f"https://{host}"
logout = f"https://{host}/*"

redirect = list(dict.fromkeys(client.get("redirectUris") or []))
origins = list(dict.fromkeys(client.get("webOrigins") or []))
attrs = dict(client.get("attributes") or {})
parts = [p for p in attrs.get("post.logout.redirect.uris", "").split("##") if p]

changed = False
if callback not in redirect:
    redirect.append(callback); changed = True
if origin not in origins:
    origins.append(origin); changed = True
if logout not in parts:
    parts.append(logout); changed = True
attrs["post.logout.redirect.uris"] = "##".join(parts)

with open(out, "w") as fh:
    json.dump({"redirectUris": redirect, "webOrigins": origins, "attributes": attrs}, fh)
print(client["id"], 1 if changed else 0)
' "${APP_HOST}" "${patch_file}") || { rm -f "${patch_file}"; die "解析当前客户端配置失败。"; }

  if [[ "${changed}" != "1" ]]; then
    rm -f "${patch_file}"
    ok "${SPA_CLIENT_ID} 已有公网回跳地址，无需修改"
    return 0
  fi

  # 容器内没有这个临时文件，直接读成字符串用 -b 传进去
  local body
  body="$(cat "${patch_file}")"
  rm -f "${patch_file}"

  "${kc[@]}" update "clients/${id}" -r "${KEYCLOAK_REALM}" -b "${body}" >/dev/null 2>&1 \
    || die "更新客户端失败。可改用 Admin Console 手工添加 redirect：https://${APP_HOST}/callback"

  ok "已为 ${SPA_CLIENT_ID} 添加："
  echo "    redirect : https://${APP_HOST}/callback"
  echo "    origin   : https://${APP_HOST}"
  echo "    logout   : https://${APP_HOST}/*"
}

cmd_print_config() {
  [[ -f "${CONFIG_FILE}" ]] || die "尚未生成 ${CONFIG_FILE}，请先运行 $0 setup"
  cat "${CONFIG_FILE}"
}

cmd_install_service() {
  require_cloudflared

  local bin unit user exec_line token_mode=0
  bin="$(command -v cloudflared)"
  user="$(id -un)"

  if [[ -n "${TUNNEL_TOKEN}" ]]; then
    token_mode=1
    exec_line="${bin} tunnel --no-autoupdate run"
  else
    [[ -f "${CONFIG_FILE}" ]] || die "缺少 ${CONFIG_FILE}，请先运行 $0 setup"
    exec_line="${bin} --config ${CONFIG_FILE} --no-autoupdate tunnel run"
  fi

  if [[ "$(uname -s)" != "Linux" ]]; then
    warn "非 Linux 系统：请用 launchd/brew services 托管下面这条命令，见文档 §6。"
    echo "  ${exec_line}"
    return 0
  fi

  unit="/etc/systemd/system/cloudflared-${TUNNEL_NAME}.service"
  log "写入 ${unit}（需要 sudo）"

  if [[ "${token_mode}" -eq 1 ]]; then
    # token 单独放 600 的 EnvironmentFile，不出现在 unit 文件与 ps 里
    local envfile="/etc/cloudflared/${TUNNEL_NAME}.env"
    sudo install -d -m 0755 /etc/cloudflared
    printf 'TUNNEL_TOKEN=%s\n' "${TUNNEL_TOKEN}" | sudo tee "${envfile}" >/dev/null
    sudo chmod 600 "${envfile}"
    ok "token 已写入 ${envfile} (600)"
    sudo tee "${unit}" >/dev/null <<EOF
[Unit]
Description=Cloudflare Tunnel for ${DOMAIN} (${TUNNEL_NAME}, token mode)
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=${user}
EnvironmentFile=${envfile}
ExecStart=${exec_line}
Restart=on-failure
RestartSec=5s
NoNewPrivileges=true

[Install]
WantedBy=multi-user.target
EOF
  else
    sudo tee "${unit}" >/dev/null <<EOF
[Unit]
Description=Cloudflare Tunnel for ${DOMAIN} (${TUNNEL_NAME})
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=${user}
ExecStart=${exec_line}
Restart=on-failure
RestartSec=5s
# 隧道只有出站连接，不需要任何入站端口
NoNewPrivileges=true

[Install]
WantedBy=multi-user.target
EOF
  fi

  sudo systemctl daemon-reload
  sudo systemctl enable --now "cloudflared-${TUNNEL_NAME}.service"
  ok "已启动 cloudflared-${TUNNEL_NAME}.service"
  systemctl --no-pager --lines=0 status "cloudflared-${TUNNEL_NAME}.service" || true
}

cmd_teardown() {
  require_cloudflared
  TUNNEL_ID="$(lookup_tunnel_id || true)"
  [[ -n "${TUNNEL_ID}" ]] || die "隧道 ${TUNNEL_NAME} 不存在"
  warn "将删除隧道 ${TUNNEL_NAME} (${TUNNEL_ID})。DNS 记录不会自动删除：${APP_HOST} / ${AUTH_HOST}"
  local answer
  read -r -p "确认删除？输入 yes: " answer
  [[ "${answer}" == "yes" ]] || die "已取消"
  cloudflared tunnel cleanup "${TUNNEL_NAME}" || true
  cloudflared tunnel delete "${TUNNEL_NAME}"
  ok "隧道已删除；记得去 Cloudflare DNS 删除两条 CNAME。"
}

case "${1:-setup}" in
  setup)              cmd_setup ;;
  run)                cmd_run ;;
  token-run)          cmd_token_run ;;
  docker-run)         cmd_docker_run ;;
  status)             cmd_status ;;
  keycloak-uris)      cmd_keycloak_public_uris ;;
  dns)                cmd_dns ;;
  print-config)       cmd_print_config ;;
  install-service)    cmd_install_service ;;
  install-cloudflared) cmd_install_cloudflared ;;
  teardown)           cmd_teardown ;;
  -h|--help|help)     usage ;;
  *)                  die "未知命令：${1}（用 --help 查看）" ;;
esac
