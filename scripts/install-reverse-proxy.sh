#!/usr/bin/env bash
# 安装/更新 TriageDeck 的 nginx 单域名 HTTPS 统一入口。
#
#   sudo ./scripts/install-reverse-proxy.sh                       # 默认 app.kevivian.com
#   sudo ./scripts/install-reverse-proxy.sh --domain app.example.com --email ops@example.com
#   sudo ./scripts/install-reverse-proxy.sh --prune-legacy         # 顺带删除历史遗留 site
#
# 做的事：
#   1. 把 deploy/nginx/triagedeck-proxy.conf 装到 /etc/nginx/snippets/
#   2. 把 deploy/nginx/triagedeck.conf 按 --domain 替换后装到
#      /etc/nginx/sites-available/triagedeck 并启用
#   3. 证书不存在时（给了 --email）：临时放一个 80 端口配置 + certbot webroot 申请
#   4. nginx -t 通过后 reload
#
# 为什么必须由 nginx 统一入口：见 docs/ops/reverse-proxy.md。
set -euo pipefail

DOMAIN="app.kevivian.com"
EMAIL=""
PRUNE_LEGACY=0
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

usage() {
  sed -n '2,12p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --domain)       DOMAIN="${2:?--domain needs a value}"; shift 2 ;;
    --email)        EMAIL="${2:?--email needs a value}"; shift 2 ;;
    --prune-legacy) PRUNE_LEGACY=1; shift ;;
    -h|--help)      usage 0 ;;
    *) echo "unknown argument: $1" >&2; usage 1 ;;
  esac
done

SUDO=""
if [[ ${EUID} -ne 0 ]]; then
  SUDO="sudo"
fi

if ! command -v nginx >/dev/null 2>&1; then
  echo "nginx 未安装。Ubuntu: sudo apt-get install -y nginx" >&2
  exit 1
fi

SRC_CONF="$REPO_ROOT/deploy/nginx/triagedeck.conf"
SRC_SNIPPET="$REPO_ROOT/deploy/nginx/triagedeck-proxy.conf"
[[ -f $SRC_CONF && -f $SRC_SNIPPET ]] || { echo "找不到 deploy/nginx/ 下的模板文件" >&2; exit 1; }

render_conf() {
  sed "s/app\.kevivian\.com/${DOMAIN//./\\.}/g" "$SRC_CONF"
}

install_snippet() {
  $SUDO mkdir -p /etc/nginx/snippets
  $SUDO install -m 0644 "$SRC_SNIPPET" /etc/nginx/snippets/triagedeck-proxy.conf
}

install_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_conf | $SUDO tee /etc/nginx/sites-available/triagedeck >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck /etc/nginx/sites-enabled/triagedeck
}

# 证书缺失时先用 80 端口把 ACME challenge 服务起来，再让 certbot 走 webroot 申请
ensure_certificate() {
  local cert_dir="/etc/letsencrypt/live/$DOMAIN"
  if [[ -f $cert_dir/fullchain.pem ]]; then
    echo "[cert] 已存在：$cert_dir/fullchain.pem"
    return
  fi
  if [[ -z $EMAIL ]]; then
    cat >&2 <<EOF
[cert] 证书不存在：$cert_dir/fullchain.pem
       二选一：
         a) 重新执行本脚本并带 --email you@example.com（自动 certbot webroot 申请）
         b) 手工申请后重跑：sudo certbot certonly --nginx -d $DOMAIN --email you@example.com --agree-tos
EOF
    exit 1
  fi

  echo "[cert] 申请 Let's Encrypt 证书：$DOMAIN"
  $SUDO mkdir -p /var/www/certbot
  local bootstrap
  bootstrap="$(mktemp)"
  cat >"$bootstrap" <<EOF
server {
    listen 80;
    listen [::]:80;
    server_name $DOMAIN;
    location /.well-known/acme-challenge/ { root /var/www/certbot; }
    location / { return 404; }
}
EOF
  $SUDO install -m 0644 "$bootstrap" /etc/nginx/sites-available/triagedeck-bootstrap
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-bootstrap /etc/nginx/sites-enabled/triagedeck-bootstrap
  rm -f "$bootstrap"
  $SUDO nginx -t
  $SUDO systemctl reload nginx
  if ! $SUDO certbot certonly --webroot -w /var/www/certbot -d "$DOMAIN" \
        --email "$EMAIL" --agree-tos --non-interactive --keep-until-expiring; then
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-bootstrap /etc/nginx/sites-available/triagedeck-bootstrap
    echo "[cert] certbot 申请失败：确认域名已解析到本机、安全组放行 80/TCP" >&2
    exit 1
  fi
  $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-bootstrap /etc/nginx/sites-available/triagedeck-bootstrap
}

prune_legacy() {
  for legacy in triagedeck-auth td-tls8443; do
    if [[ -e /etc/nginx/sites-enabled/$legacy || -e /etc/nginx/sites-available/$legacy ]]; then
      echo "[prune] 删除历史遗留 site：$legacy"
      $SUDO rm -f "/etc/nginx/sites-enabled/$legacy" "/etc/nginx/sites-available/$legacy"
    fi
  done
}

echo "[1/5] 检查上游端口"
for p in 8080 8081; do
  if ! ss -ltn 2>/dev/null | grep -q ":$p "; then
    echo "      警告：127.0.0.1:$p 未被监听，先把栈起来（docker compose -f compose.server.yml up -d）" >&2
  fi
done

echo "[2/5] 证书"
ensure_certificate

echo "[3/5] 安装 site 与 snippet"
install_snippet
install_site
[[ $PRUNE_LEGACY -eq 1 ]] && prune_legacy

echo "[4/5] nginx -t"
$SUDO nginx -t

echo "[5/5] reload"
$SUDO systemctl reload nginx

cat <<EOF

完成。浏览器入口：https://$DOMAIN
自检：
  curl -sS https://$DOMAIN/actuator/health
  curl -sS https://$DOMAIN/runtime-config.js
  curl -sS https://$DOMAIN/realms/triagedeck/.well-known/openid-configuration

注意：Keycloak 的 issuer 由 /opt/triagedeck/.env 的 KEYCLOAK_PUBLIC_URL 决定，
必须等于 https://$DOMAIN，否则登录后 401 循环（改完重建 keycloak 与 app）。
EOF
