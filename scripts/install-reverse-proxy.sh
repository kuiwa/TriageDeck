#!/usr/bin/env bash
# 安装/更新 TriageDeck 的 nginx HTTPS 统一入口（控制台 + 官网首页）。
#
#   sudo ./scripts/install-reverse-proxy.sh                       # app.kevivian.com + kevivian.com
#   sudo ./scripts/install-reverse-proxy.sh --domain app.example.com --email ops@example.com
#   sudo ./scripts/install-reverse-proxy.sh --landing-domain example.com
#   sudo ./scripts/install-reverse-proxy.sh --learn-domain learn.example.com   # 学习中心子域
#   sudo ./scripts/install-reverse-proxy.sh --retail-domain retail.example.com # 零售子域（个人学习）
#   sudo ./scripts/install-reverse-proxy.sh --invest-domain invest.example.com # 投资助手子域
#   sudo ./scripts/install-reverse-proxy.sh --no-landing           # 只装控制台
#   sudo ./scripts/install-reverse-proxy.sh --no-retail            # 不装零售子域
#   sudo ./scripts/install-reverse-proxy.sh --no-invest            # 不装投资助手子域
#   sudo ./scripts/install-reverse-proxy.sh --prune-legacy         # 顺带删除历史遗留 site
#   sudo ./scripts/install-reverse-proxy.sh --no-ip-entry           # 不装 IP 跳转站点
#   sudo ./scripts/install-reverse-proxy.sh --admin-basic-auth      # /admin/ 走 Basic Auth
#   sudo ./scripts/install-reverse-proxy.sh --no-admin-access       # /admin/ 直接 deny all
#
# 做的事：
#   1. 把 deploy/nginx/triagedeck-proxy.conf 装到 /etc/nginx/snippets/
#   2. 把 deploy/nginx/triagedeck.conf 按 --domain 替换后装到
#      /etc/nginx/sites-available/triagedeck 并启用
#   3. 把 deploy/nginx/triagedeck-landing.conf 按 --landing-domain 替换后装到
#      /etc/nginx/sites-available/triagedeck-landing 并启用（--no-landing 时移除）
#   4. 把 deploy/nginx/triagedeck-ip.conf 装成 80 default_server 的 IP 跳转站点
#      + 443 default_server（SSL 握手直接拒绝，IP 扫描拿不到指纹）
#      （301 到 https://<domain>；--no-ip-entry 时移除）
#   5. 渲染 /admin/ 访问策略（默认 auto：htpasswd 存在则 Basic Auth，否则 deny all）
#   6. 证书不存在时（给了 --email）：临时放一个 80 端口配置 + certbot webroot 申请
#      （控制台一个 lineage；官网一个 lineage，SAN 含 www.<landing-domain>）
#   7. nginx -t 通过后 reload
#
# 为什么必须由 nginx 统一入口：见 docs/ops/reverse-proxy.md。
set -euo pipefail

DOMAIN="app.kevivian.com"
LANDING_DOMAIN="kevivian.com"
LEARN_DOMAIN="learn.kevivian.com"
RETAIL_DOMAIN="retail.kevivian.com"
INVEST_DOMAIN="invest.kevivian.com"
EMAIL=""
PRUNE_LEGACY=0
IP_ENTRY=1
# auto | basic | deny：/admin/（Keycloak 管理后台）的访问策略，默认失败关闭。
ADMIN_ACCESS="auto"
ADMIN_HTPASSWD="/etc/nginx/triagedeck-admin.htpasswd"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

usage() {
  sed -n '2,24p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --domain)           DOMAIN="${2:?--domain needs a value}"; shift 2 ;;
    --landing-domain)   LANDING_DOMAIN="${2:?--landing-domain needs a value}"; shift 2 ;;
    --no-landing)       LANDING_DOMAIN=""; shift ;;
    --learn-domain)     LEARN_DOMAIN="${2:?--learn-domain needs a value}"; shift 2 ;;
    --no-learn)         LEARN_DOMAIN=""; shift ;;
    --retail-domain)    RETAIL_DOMAIN="${2:?--retail-domain needs a value}"; shift 2 ;;
    --no-retail)        RETAIL_DOMAIN=""; shift ;;
    --invest-domain)    INVEST_DOMAIN="${2:?--invest-domain needs a value}"; shift 2 ;;
    --no-invest)        INVEST_DOMAIN=""; shift ;;
    --email)            EMAIL="${2:?--email needs a value}"; shift 2 ;;
    --prune-legacy)     PRUNE_LEGACY=1; shift ;;
    --ip-entry)         IP_ENTRY=1; shift ;;
    --no-ip-entry)      IP_ENTRY=0; shift ;;
    --admin-basic-auth) ADMIN_ACCESS="basic"; shift ;;
    --no-admin-access)  ADMIN_ACCESS="deny"; shift ;;
    -h|--help)          usage 0 ;;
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
SRC_LANDING_CONF="$REPO_ROOT/deploy/nginx/triagedeck-landing.conf"
SRC_LEARN_CONF="$REPO_ROOT/deploy/nginx/triagedeck-learn.conf"
SRC_RETAIL_CONF="$REPO_ROOT/deploy/nginx/triagedeck-retail.conf"
SRC_INVEST_CONF="$REPO_ROOT/deploy/nginx/triagedeck-invest.conf"
SRC_SNIPPET="$REPO_ROOT/deploy/nginx/triagedeck-proxy.conf"
SRC_IP_CONF="$REPO_ROOT/deploy/nginx/triagedeck-ip.conf"
[[ -f $SRC_CONF && -f $SRC_SNIPPET ]] || { echo "找不到 deploy/nginx/ 下的模板文件" >&2; exit 1; }
[[ -z $LANDING_DOMAIN || -f $SRC_LANDING_CONF ]] || { echo "找不到 deploy/nginx/triagedeck-landing.conf" >&2; exit 1; }
[[ -z $LEARN_DOMAIN || -f $SRC_LEARN_CONF ]] || { echo "找不到 deploy/nginx/triagedeck-learn.conf" >&2; exit 1; }
[[ -z $RETAIL_DOMAIN || -f $SRC_RETAIL_CONF ]] || { echo "找不到 deploy/nginx/triagedeck-retail.conf" >&2; exit 1; }
[[ -z $INVEST_DOMAIN || -f $SRC_INVEST_CONF ]] || { echo "找不到 deploy/nginx/triagedeck-invest.conf" >&2; exit 1; }
if [[ $ADMIN_ACCESS == basic && ! -f $ADMIN_HTPASSWD ]]; then
  cat >&2 <<EOF
[admin] 指定了 --admin-basic-auth，但凭据文件不存在：$ADMIN_HTPASSWD
        先创建（不要把密码写进仓库/脚本）：
          sudo apt-get install -y apache2-utils
          sudo htpasswd -c $ADMIN_HTPASSWD <user>
        然后重跑本脚本。
EOF
  exit 1
fi


# 模板里的域名是字面量，按参数整体替换（含证书路径与 www. 前缀）。
# /admin/ 的访问策略同时在这里渲染：@@ADMIN_ACCESS@@ 整行替换为 Basic Auth 或 deny all。
admin_mode() {
  case "$ADMIN_ACCESS" in
    deny) echo deny ;;
    *)    if [[ -f $ADMIN_HTPASSWD ]]; then echo basic; else echo deny; fi ;;
  esac
}

admin_access_directives() {
  if [[ $(admin_mode) == deny ]]; then
    printf '        deny all;'
  else
    # $td_admin_basic 由 admin_map_block 定义：带 Bearer 的请求为 off，其余要求 Basic。
    printf '        auth_basic $td_admin_basic;\n        auth_basic_user_file %s;' "$ADMIN_HTPASSWD"
  fi
}

# Admin Console 的 SPA 用 Authorization: Bearer 调 /admin/realms/**，而 Bearer 会顶掉
# 浏览器缓存的 Basic 凭据。若那里也强制 Basic，登录成功后所有 REST 调用都被 nginx 401，
# 控制台就反复跳回登录页（ADR-0030 记录的实测现象）。
# 这里用 map 放行 Bearer 请求，令牌由 Keycloak 自己校验；其余请求照旧要 Basic。
admin_map_block() {
  if [[ $(admin_mode) == deny ]]; then
    printf '    # /admin/ 全禁（--no-admin-access），无需 Basic Auth 例外'
    return
  fi
  cat <<MAP
    map \$http_authorization \$td_admin_basic {
        default       "TriageDeck Keycloak Admin";
        "~*^Bearer "  "off";
    }
MAP
}

render_conf() {
  local directives map_block rendered
  directives="$(admin_access_directives)"
  map_block="$(admin_map_block)"
  # 多行替换值只能走环境变量（awk -v 不接受换行）；只匹配「整行就是占位符」，
  # 避免把注释里提到的标记也替换掉（否则 auth_basic 会被插到 server 作用域，整站都要求登录）。
  rendered="$(
    sed "s/app\\.kevivian\\.com/${DOMAIN//./\\.}/g" "$SRC_CONF" \
      | ADMIN_VA="$directives" \
        awk '{ if ($0 ~ /^[[:space:]]*@@ADMIN_ACCESS@@[[:space:]]*$/) print ENVIRON["ADMIN_VA"]; else print }' \
      | ADMIN_VM="$map_block" \
        awk '{ if ($0 ~ /^[[:space:]]*@@ADMIN_MAP@@[[:space:]]*$/) print ENVIRON["ADMIN_VM"]; else print }' \
  )"
  if grep -q '@@ADMIN_' <<<"$rendered"; then
    echo "internal error: /admin/ 访问策略占位未被替换" >&2
    return 1
  fi
  printf '%s\n' "$rendered"
}

render_landing_conf() {
  sed "s/kevivian\.com/${LANDING_DOMAIN//./\\.}/g" "$SRC_LANDING_CONF"
}

render_learn_conf() {
  sed "s/learn\.kevivian\.com/${LEARN_DOMAIN//./\\.}/g" "$SRC_LEARN_CONF"
}

render_retail_conf() {
  sed "s/retail\.kevivian\.com/${RETAIL_DOMAIN//./\\.}/g" "$SRC_RETAIL_CONF"
}

render_invest_conf() {
  sed "s/invest\.kevivian\.com/${INVEST_DOMAIN//./\\.}/g" "$SRC_INVEST_CONF"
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

render_ip_conf() {
  sed "s/app\.kevivian\.com/${DOMAIN//./\\.}/g" "$SRC_IP_CONF"
}

install_ip_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_ip_conf | $SUDO tee /etc/nginx/sites-available/triagedeck-ip >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-ip /etc/nginx/sites-enabled/triagedeck-ip
}

remove_ip_site() {
  if [[ -e /etc/nginx/sites-enabled/triagedeck-ip ]]; then
    echo "[ip] 移除 IP 跳转站点（--no-ip-entry）"
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-ip /etc/nginx/sites-available/triagedeck-ip
  fi
}

install_landing_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_landing_conf | $SUDO tee /etc/nginx/sites-available/triagedeck-landing >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-landing /etc/nginx/sites-enabled/triagedeck-landing
}

install_learn_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_learn_conf | $SUDO tee /etc/nginx/sites-available/triagedeck-learn >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-learn /etc/nginx/sites-enabled/triagedeck-learn
}

remove_learn_site() {
  if [[ -e /etc/nginx/sites-enabled/triagedeck-learn ]]; then
    echo "[learn] 移除学习中心 site（--no-learn）"
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-learn /etc/nginx/sites-available/triagedeck-learn
  fi
}

install_retail_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_retail_conf | $SUDO tee /etc/nginx/sites-available/triagedeck-retail >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-retail /etc/nginx/sites-enabled/triagedeck-retail
}

remove_retail_site() {
  if [[ -e /etc/nginx/sites-enabled/triagedeck-retail ]]; then
    echo "[retail] 移除零售 site（--no-retail）"
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-retail /etc/nginx/sites-available/triagedeck-retail
  fi
}

install_invest_site() {
  $SUDO mkdir -p /etc/nginx/sites-available /etc/nginx/sites-enabled
  render_invest_conf | $SUDO tee /etc/nginx/sites-available/triagedeck-invest >/dev/null
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-invest /etc/nginx/sites-enabled/triagedeck-invest
}

remove_invest_site() {
  if [[ -e /etc/nginx/sites-enabled/triagedeck-invest ]]; then
    echo "[invest] 移除投资助手 site（--no-invest）"
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-invest /etc/nginx/sites-available/triagedeck-invest
  fi
}

remove_landing_site() {
  if [[ -e /etc/nginx/sites-enabled/triagedeck-landing ]]; then
    echo "[landing] 移除官网 site（--no-landing）"
    $SUDO rm -f /etc/nginx/sites-enabled/triagedeck-landing /etc/nginx/sites-available/triagedeck-landing
  fi
}

# 证书缺失时先用 80 端口把 ACME challenge 服务起来，再让 certbot 走 webroot 申请。
# 用法：ensure_certificate <primary-domain> [extra-domain...]
# 一条 lineage 覆盖所有名字，SAN 里包含 extras（官网需要 www.<domain>）。
ensure_certificate() {
  local primary="$1"; shift
  local extras=("$@")
  local cert_dir="/etc/letsencrypt/live/$primary"
  if [[ -f $cert_dir/fullchain.pem ]]; then
    echo "[cert] 已存在：$cert_dir/fullchain.pem"
    return
  fi

  local names="$primary"
  local manual_flags="-d $primary"
  for extra in "${extras[@]}"; do
    names="$names $extra"
    manual_flags="$manual_flags -d $extra"
  done

  if [[ -z $EMAIL ]]; then
    cat >&2 <<EOF
[cert] 证书不存在：$cert_dir/fullchain.pem
       二选一：
         a) 重新执行本脚本并带 --email you@example.com（自动 certbot webroot 申请）
         b) 手工申请后重跑：sudo certbot certonly --nginx $manual_flags --email you@example.com --agree-tos
EOF
    exit 1
  fi

  echo "[cert] 申请 Let's Encrypt 证书：$names"
  $SUDO mkdir -p /var/www/certbot
  local bootstrap
  bootstrap="$(mktemp)"
  cat >"$bootstrap" <<EOF
server {
    listen 80;
    listen [::]:80;
    server_name $names;
    location /.well-known/acme-challenge/ { root /var/www/certbot; }
    location / { return 404; }
}
EOF
  $SUDO install -m 0644 "$bootstrap" /etc/nginx/sites-available/triagedeck-bootstrap
  $SUDO ln -sfn /etc/nginx/sites-available/triagedeck-bootstrap /etc/nginx/sites-enabled/triagedeck-bootstrap
  rm -f "$bootstrap"
  $SUDO nginx -t
  $SUDO systemctl reload nginx

  local certbot_args=(--webroot -w /var/www/certbot -d "$primary")
  for extra in "${extras[@]}"; do certbot_args+=(-d "$extra"); done
  if ! $SUDO certbot certonly "${certbot_args[@]}" \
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

echo "[1/6] 检查上游端口"
for p in 8080 8081; do
  if ! ss -ltn 2>/dev/null | grep -q ":$p "; then
    echo "      警告：127.0.0.1:$p 未被监听，先把栈起来（docker compose -f compose.server.yml up -d）" >&2
  fi
done

echo "[2/6] 控制台证书"
ensure_certificate "$DOMAIN"

if [[ -n $LANDING_DOMAIN ]]; then
  echo "[3/6] 官网证书"
  ensure_certificate "$LANDING_DOMAIN" "www.$LANDING_DOMAIN"
else
  echo "[3/6] 官网已禁用（--no-landing），跳过证书"
fi

if [[ -n $LEARN_DOMAIN ]]; then
  echo "[3b/6] 学习中心证书"
  ensure_certificate "$LEARN_DOMAIN"
else
  echo "[3b/6] 学习中心已禁用（--no-learn），跳过证书"
fi

if [[ -n $RETAIL_DOMAIN ]]; then
  echo "[3c/6] 零售证书"
  ensure_certificate "$RETAIL_DOMAIN"
else
  echo "[3c/6] 零售已禁用（--no-retail），跳过证书"
fi

if [[ -n $INVEST_DOMAIN ]]; then
  echo "[3d/6] 投资助手证书"
  ensure_certificate "$INVEST_DOMAIN"
else
  echo "[3d/6] 投资助手已禁用（--no-invest），跳过证书"
fi

echo "[4/6] 安装 site 与 snippet"
install_snippet
install_site
if [[ -n $LANDING_DOMAIN ]]; then
  install_landing_site
else
  remove_landing_site
fi
if [[ -n $LEARN_DOMAIN ]]; then
  install_learn_site
else
  remove_learn_site
fi
if [[ -n $RETAIL_DOMAIN ]]; then
  install_retail_site
else
  remove_retail_site
fi
if [[ -n $INVEST_DOMAIN ]]; then
  install_invest_site
else
  remove_invest_site
fi
if [[ $IP_ENTRY -eq 1 ]]; then
  install_ip_site
else
  remove_ip_site
fi
[[ $PRUNE_LEGACY -eq 1 ]] && prune_legacy

echo "[5/6] nginx -t"
$SUDO nginx -t

echo "[6/6] reload"
$SUDO systemctl reload nginx

cat <<EOF

完成。
  控制台：https://$DOMAIN
EOF

if [[ -n $LANDING_DOMAIN ]]; then
  cat <<EOF
  官网：  https://$LANDING_DOMAIN
EOF
fi
if [[ -n $LEARN_DOMAIN ]]; then
  cat <<EOF
  学习中心：https://$LEARN_DOMAIN
EOF
fi
if [[ -n $INVEST_DOMAIN ]]; then
  cat <<EOF
  投资助手：https://$INVEST_DOMAIN
EOF
fi
if [[ -n $RETAIL_DOMAIN ]]; then
  cat <<EOF
  零售平台：https://$RETAIL_DOMAIN
EOF
fi

cat <<EOF

自检：
  curl -sS https://$DOMAIN/actuator/health
  curl -sS https://$DOMAIN/runtime-config.js
  curl -sS https://$DOMAIN/realms/triagedeck/.well-known/openid-configuration
  curl -sI https://$DOMAIN/admin/                # 期望 401（或 403，取决于策略）
  curl -sI -u <user>:<pass> https://$DOMAIN/admin/  # 期望 302/200，且 admin console 能打开
EOF

if [[ -n $LANDING_DOMAIN ]]; then
  cat <<EOF
  curl -sI https://$LANDING_DOMAIN/
  curl -sI https://www.$LANDING_DOMAIN/        # 期望 301 到 https://$LANDING_DOMAIN/
  curl -sI https://$LEARN_DOMAIN/              # 期望 200（SPA 首页）
  curl -sS https://$LEARN_DOMAIN/runtime-config.js
EOF
fi

cat <<EOF

/admin/ 访问策略：$ADMIN_ACCESS
  auto  = 凭据文件存在则 Basic Auth，否则 deny all
  basic = 强制 Basic Auth（文件缺失会直接报错）
  deny  = 一律 403
  凭据文件：$ADMIN_HTPASSWD（在服务器上生成，不进仓库）
  改密码：sudo htpasswd $ADMIN_HTPASSWD <user> && sudo systemctl reload nginx

注意：Keycloak 的 issuer 由 /opt/triagedeck/.env 的 KEYCLOAK_PUBLIC_URL 决定，
必须等于 https://$DOMAIN，否则登录后 401 循环（改完重建 keycloak 与 app）。
EOF
