#!/usr/bin/env bash
set -Eeuo pipefail

image_tag="${1:?image tag is required}"
stage_dir="${2:?staging directory is required}"
deploy_dir="/opt/triagedeck"
env_file="$deploy_dir/.env"
# 可选：第三方镜像代理的可信源（例如 ghcr.io）。TCR 直连时留空，跳过跨仓库 digest 比对与回退。
canonical_registry="${TRIAGEDECK_CANONICAL_REGISTRY:-ghcr.io}"
image_name=""
rollback_tag="rollback"
deployment_started=0
backup_dir="$deploy_dir/.deploy-backup"
managed_files=(docker-compose.yml compose.server.yml)
keycloak_client_patch="triagedeck-spa-client.patch.json"
keycloak_patch_rel="keycloak/$keycloak_client_patch"
guest_client_patch="triagedeck-guest-client.patch.json"
guest_patch_rel="keycloak/$guest_client_patch"
default_compose_files=(-f docker-compose.yml -f compose.server.yml)
active_compose_files=("${default_compose_files[@]}")
issuer_expectation=""

if [[ ! "$image_tag" =~ ^[0-9a-f]{40}$ ]]; then
  echo "Image tag must be a full commit SHA." >&2
  exit 1
fi
if [[ "$stage_dir" != "/tmp/triagedeck-deploy-$image_tag" ]]; then
  echo "Unexpected deployment staging directory." >&2
  exit 1
fi
if (( EUID == 0 )); then
  echo "Run the deployment as the dedicated non-root deploy user." >&2
  exit 1
fi

cd "$deploy_dir"
if [[ ! -f "$env_file" || ! -f "$deploy_dir/keycloak/realm-export.json" ]]; then
  echo "The server .env and Keycloak realm file must be provisioned before deployment." >&2
  exit 1
fi
if ! command -v docker >/dev/null || ! command -v curl >/dev/null || ! command -v python3 >/dev/null; then
  echo "Docker, curl, and Python 3 are required on the deployment server." >&2
  exit 1
fi

compose() {
  docker compose "${active_compose_files[@]}" "$@"
}

# 部署目录由运维预先创建（见 docs/ops/cd-deployment.md）。
# 判定标准只看**目录是否可写**：同目录内「写临时文件 + mv」即可原子替换任何已有文件，
# 不需要对目标文件本身有写权限。这样别人 `git clone` 或历史部署留下的文件
# （属主不是 deploy）不会再阻断 CD，也不必每次登录服务器手工 chown。
require_writable_dir() {
  local dir="$1"
  if [[ ! -d "$dir" || ! -w "$dir" ]]; then
    echo "Deployment aborted: directory $dir must exist and be writable by $(id -un)." >&2
    echo "Fix once on the server, then re-run the deployment:" >&2
    echo "  sudo mkdir -p '$dir' && sudo chown $(id -un):$(id -gn) '$dir' && sudo chmod 2775 '$dir'" >&2
    return 1
  fi
  return 0
}

require_readable_file() {
  local file="$1"
  if [[ ! -r "$file" ]]; then
    echo "Deployment aborted: file $file must be readable by $(id -un)." >&2
    echo "Fix once on the server, then re-run the deployment:" >&2
    echo "  sudo chmod 644 '$file'" >&2
    return 1
  fi
  return 0
}

# 原子替换：先在同一目录写临时文件，再 mv 覆盖目标。
# 仅在目标已存在且不属于部署用户时给出提示，但不阻断（mv 只依赖目录权限）。
install_atomic() {
  local mode="$1"
  local src="$2"
  local target="$3"
  local dir temp_file
  dir="$(dirname "$target")"
  if [[ -e "$target" && ! -w "$target" ]]; then
    echo "Replacing $target via atomic rename (owned by another user; directory is writable)."
  fi
  temp_file="$(mktemp "$dir/.deploy.XXXXXX")"
  if ! install -m "$mode" -- "$src" "$temp_file"; then
    rm -f -- "$temp_file"
    return 1
  fi
  mv -f -- "$temp_file" "$target"
}

# 往 .env 追加一行；同样用临时文件 + mv，避免目标文件不可写时失败。
append_line_atomic() {
  local target="$1"
  local line="$2"
  local dir temp_file
  dir="$(dirname "$target")"
  temp_file="$(mktemp "$dir/.deploy.XXXXXX")"
  if ! { cat -- "$target"; printf '%s\n' "$line"; } > "$temp_file"; then
    rm -f -- "$temp_file"
    return 1
  fi
  chmod 600 "$temp_file"
  mv -f -- "$temp_file" "$target"
}

# 用 stdin 内容原子替换目标文件（保持 600，适合 .env）。
rewrite_atomic() {
  local target="$1"
  local dir temp_file
  dir="$(dirname "$target")"
  temp_file="$(mktemp "$dir/.deploy.XXXXXX")"
  if ! cat > "$temp_file"; then
    rm -f -- "$temp_file"
    return 1
  fi
  chmod 600 "$temp_file"
  mv -f -- "$temp_file" "$target"
}

require_writable_dir "$deploy_dir" || exit 1
require_readable_file "$env_file" || exit 1
require_writable_dir "$deploy_dir/keycloak" || exit 1
for managed_file in "${managed_files[@]}"; do
  # 已存在的 Compose 文件必须可读，否则 compose config 无法解析旧配置。
  if [[ -e "$deploy_dir/$managed_file" ]]; then
    require_readable_file "$deploy_dir/$managed_file" || exit 1
  fi
done
if [[ -f "$deploy_dir/$keycloak_patch_rel" ]]; then
  require_readable_file "$deploy_dir/$keycloak_patch_rel" || exit 1
fi
if [[ -f "$deploy_dir/$guest_patch_rel" ]]; then
  require_readable_file "$deploy_dir/$guest_patch_rel" || exit 1
fi

tag_count="$(awk '/^TRIAGEDECK_IMAGE_TAG=/{count++} END{print count+0}' "$env_file")"
if [[ "$tag_count" != "1" ]]; then
  echo "The server .env must contain exactly one TRIAGEDECK_IMAGE_TAG entry." >&2
  exit 1
fi

# 容器端口绑到 0.0.0.0 / :: 会让 8080、8081 直接对公网开放，绕过 nginx 的 /admin/
# 访问控制（ADR-0030）。默认只允许回环，排障也不能用「全网开放」的方式。
for bind_key in TRIAGEDECK_APP_HOST_BIND TRIAGEDECK_KEYCLOAK_HOST_BIND; do
  bind_value="$(sed -n "s/^${bind_key}=//p" "$env_file" | tail -n 1)"
  case "$bind_value" in
    ""|127.0.0.1|localhost) ;;
    0.0.0.0|::|"[::]"|'[::]')
      echo "Deployment aborted: ${bind_key}=${bind_value} would expose the container to the internet." >&2
      echo "Use ${bind_key}=127.0.0.1 and route public traffic through nginx (ADR-0030)." >&2
      exit 1
      ;;
    *)
      echo "WARNING: ${bind_key}=${bind_value} is not loopback; make sure the cloud firewall blocks it." >&2
      ;;
  esac
done

# 天气规则：仓库只在镜像里提供默认配置（classpath:weather-alert-rules.json）。
# 服务器独有配置放在部署目录自己的 weather/ 子目录，不放进仓库工作树，也不由 CD 下发；
# 该目录为空时应用会用默认配置生成一份，因此缺自定义配置不会导致启动失败。
weather_rules_dir="$deploy_dir/weather"
weather_rules_file="$weather_rules_dir/weather-alert-rules.json"
legacy_rules_file="$deploy_dir/weather-alert-rules.json"
mkdir -p -- "$weather_rules_dir"
# 旧版本把规则文件放在部署目录根部（或用 WEATHER_RULES_HOST_FILE 指定单文件），
# 迁移到 weather/ 子目录（不覆盖已有的新文件）。
legacy_configured_rules_file="$(sed -n 's/^WEATHER_RULES_HOST_FILE=//p' "$env_file" | tail -n 1)"
if [[ -f "$legacy_configured_rules_file" && ! -f "$weather_rules_file" ]]; then
  if [[ "$legacy_configured_rules_file" == "$deploy_dir"/* ]]; then
    mv -- "$legacy_configured_rules_file" "$weather_rules_file"
  else
    install_atomic 644 "$legacy_configured_rules_file" "$weather_rules_file"
  fi
fi
if [[ -f "$legacy_rules_file" && ! -f "$weather_rules_file" ]]; then
  mv -- "$legacy_rules_file" "$weather_rules_file"
fi
# 迁移完成后删除部署目录根部残留的旧文件，避免与新位置混淆。
if [[ -f "$legacy_rules_file" && -f "$weather_rules_file" && "$legacy_rules_file" != "$weather_rules_file" ]]; then
  rm -f -- "$legacy_rules_file"
fi
if ! grep -q '^WEATHER_RULES_HOST_DIR=' "$env_file"; then
  append_line_atomic "$env_file" "WEATHER_RULES_HOST_DIR=$weather_rules_dir"
fi
# 旧的单文件变量已废弃，注释掉避免与新目录变量混淆。
awk '{ sub(/^WEATHER_RULES_HOST_FILE=/, "# WEATHER_RULES_HOST_FILE="); print }' \
  "$env_file" | rewrite_atomic "$env_file"

# 挂载目录必须是目录，规则文件（若存在）必须是普通文件；否则容器会读到空内容后启动即崩，
# 这里提前给出可执行的错误，而不是等到 up --wait 判 unhealthy 再回滚。
configured_rules_dir="$(sed -n 's/^WEATHER_RULES_HOST_DIR=//p' "$env_file" | tail -n 1)"
configured_rules_dir="${configured_rules_dir:-$weather_rules_dir}"
if [[ -e "$configured_rules_dir" && ! -d "$configured_rules_dir" ]]; then
  echo "WEATHER_RULES_HOST_DIR must be a directory, but it is not: $configured_rules_dir" >&2
  exit 1
fi
configured_rules_file="$configured_rules_dir/weather-alert-rules.json"
if [[ -e "$configured_rules_file" && ! -f "$configured_rules_file" ]]; then
  echo "Weather rules path must be a regular file, but it is not: $configured_rules_file" >&2
  echo "Remove the stray path and re-run the deployment." >&2
  exit 1
fi

if ! compose config --quiet; then
  echo "The server Compose configuration is invalid." >&2
  exit 1
fi

# Snapshot the running deployment before replacing any file, so a failed deploy
# can restore the previous image together with the Compose setup it ran with.
rm -rf -- "$backup_dir"
mkdir -p -- "$backup_dir"
for file in "${managed_files[@]}"; do
  if [[ -f "$file" ]]; then
    cp -p -- "$file" "$backup_dir/$file"
  fi
done
if [[ -f "$keycloak_patch_rel" ]]; then
  mkdir -p -- "$backup_dir/keycloak"
  cp -p -- "$keycloak_patch_rel" "$backup_dir/$keycloak_patch_rel"
fi
if [[ -f "$guest_patch_rel" ]]; then
  mkdir -p -- "$backup_dir/keycloak"
  cp -p -- "$guest_patch_rel" "$backup_dir/$guest_patch_rel"
fi
container_id="$(compose ps -q app)"
if [[ -z "$container_id" ]]; then
  echo "An existing app container is required so a failed deployment can be rolled back." >&2
  exit 1
fi
previous_image_id="$(docker inspect --format='{{.Image}}' "$container_id")"
previous_image_name="$(docker inspect --format='{{.Config.Image}}' "$container_id")"
previous_image_name="${previous_image_name%:*}"
previous_config_files="$(docker inspect \
  --format='{{index .Config.Labels "com.docker.compose.project.config_files"}}' \
  "$container_id" 2>/dev/null || true)"
docker image tag "$previous_image_id" "$previous_image_name:$rollback_tag"
cat > "$backup_dir/rollback-image.yml" <<EOF
services:
  app:
    image: $previous_image_name:$rollback_tag
    build: !reset null
EOF

for file in "${managed_files[@]}"; do
  if [[ ! -f "$stage_dir/$file" ]]; then
    echo "Missing staged deployment file: $file" >&2
    exit 1
  fi
  install_atomic 644 "$stage_dir/$file" "$deploy_dir/$file"
done
# Keycloak 客户端配置副本：CD 会一并下发；缺失时沿用服务器已有文件（不阻断部署）。
if [[ -f "$stage_dir/$keycloak_patch_rel" ]]; then
  install_atomic 644 "$stage_dir/$keycloak_patch_rel" "$deploy_dir/$keycloak_patch_rel"
fi
if [[ -f "$stage_dir/$guest_patch_rel" ]]; then
  install_atomic 644 "$stage_dir/$guest_patch_rel" "$deploy_dir/$guest_patch_rel"
fi

set_image_tag() {
  local tag="$1"
  local temp_file
  temp_file="$(mktemp "$deploy_dir/.env.deploy.XXXXXX")"
  if ! awk -v tag="$tag" '
      /^TRIAGEDECK_IMAGE_TAG=/ {
        count++
        print "TRIAGEDECK_IMAGE_TAG=" tag
        next
      }
      { print }
      END { if (count != 1) exit 1 }
    ' "$env_file" > "$temp_file"; then
    rm -f -- "$temp_file"
    echo "Could not update TRIAGEDECK_IMAGE_TAG in the server .env." >&2
    return 1
  fi
  chmod 600 "$temp_file"
  mv -- "$temp_file" "$env_file"
}

refresh_issuer_expectation() {
  issuer_expectation="$(compose config --format json | python3 -c '
import json, sys
env = json.load(sys.stdin)["services"]["app"]["environment"]
pairs = dict(item.split("=", 1) for item in env) if isinstance(env, list) else env
print(pairs["KEYCLOAK_ISSUER_URI"])
')" || {
    echo "Could not resolve the app KEYCLOAK_ISSUER_URI from the Compose configuration." >&2
    return 1
  }
}

refresh_image_name() {
  image_name="$(compose config --format json | python3 -c '
import json, sys
image = json.load(sys.stdin)["services"]["app"]["image"]
print(image.rsplit(":", 1)[0])
')" || {
    echo "Could not resolve the app image name from the Compose configuration." >&2
    return 1
  }
}

# A registry mirror is a third-party cache: compare the manifest digest it serves
# with the digest published to the configured canonical registry before deploying
# anything from it. Direct registries such as TCR do not set a canonical registry.
verify_published_digest() {
  local mirror_registry="${image_name%%/*}"
  local repository="${image_name#*/}"
  if [[ -z "$canonical_registry" || "$mirror_registry" == "$canonical_registry" ]]; then
    return 0
  fi
  python3 - "$canonical_registry" "$mirror_registry" "$repository" "$image_tag" <<'PY'
import json, sys, urllib.request

canonical, mirror, repository, tag = sys.argv[1:5]
accept = ",".join([
    "application/vnd.oci.image.index.v1+json",
    "application/vnd.docker.distribution.manifest.list.v2+json",
    "application/vnd.oci.image.manifest.v1+json",
    "application/vnd.docker.distribution.manifest.v2+json",
])

def anonymous_token(host):
    try:
        body = urllib.request.urlopen(
            f"https://{host}/token?scope=repository:{repository}:pull&service={host}",
            timeout=8).read()
        return json.loads(body).get("token")
    except Exception:
        return None

def manifest_digest(host):
    request = urllib.request.Request(
        f"https://{host}/v2/{repository}/manifests/{tag}", method="HEAD")
    request.add_header("Accept", accept)
    token = anonymous_token(host)
    if token:
        request.add_header("Authorization", "Bearer " + token)
    for _ in range(2):
        try:
            with urllib.request.urlopen(request, timeout=10) as response:
                return response.headers.get("Docker-Content-Digest")
        except Exception:
            continue
    return None

expected = manifest_digest(canonical)
actual = manifest_digest(mirror)
if not expected or not actual:
    # This host cannot reliably reach ghcr.io (that is why a mirror is configured
    # at all), so an unreachable manifest endpoint must not block a deployment.
    # A mismatch between two digests that were both retrieved still fails.
    print(
        f"Could not compare registry manifests (expected={expected!r}, actual={actual!r});"
        " continuing without the mirror digest check.",
        file=sys.stderr)
    sys.exit(0)
if expected != actual:
    print(f"Registry mirror {mirror} serves {actual!r} instead of {expected!r}.", file=sys.stderr)
    sys.exit(1)
print(f"Registry mirror {mirror} serves the published manifest {expected}.")
PY
}

# Transfers from this host to the container CDN stall without erroring: the TCP
# connection stays open while no byte arrives, so a single long pull can burn
# 15 minutes and still fail. Retry with a short timeout to force a fresh
# connection, and fall back to the canonical registry if the mirror keeps stalling.
pull_image_with_retries() {
  local ref="$1"
  local attempt
  for attempt in 1 2 3 4; do
    if timeout 180 docker pull --quiet "$ref"; then
      return 0
    fi
    echo "Pull attempt $attempt for $ref did not finish; retrying in 15s." >&2
    sleep 15
  done
  return 1
}

ensure_app_image() {
  if docker image inspect "$image_name:$image_tag" >/dev/null 2>&1; then
    echo "Image $image_name:$image_tag is already present locally; skipping the registry pull."
    return 0
  fi
  local mirror="${image_name%%/*}"
  local repository="${image_name#*/}"
  if pull_image_with_retries "$image_name:$image_tag"; then
    return 0
  fi
  if [[ -z "$canonical_registry" || "$mirror" == "$canonical_registry" ]]; then
    echo "Could not pull $image_name:$image_tag." >&2
    return 1
  fi
  local canonical_reference="$canonical_registry/$repository:$image_tag"
  echo "Mirror $mirror kept stalling; trying $canonical_registry directly." >&2
  if pull_image_with_retries "$canonical_reference"; then
    # Compose still resolves the configured repository, so keep that name.
    docker tag "$canonical_reference" "$image_name:$image_tag"
    return 0
  fi
  echo "Could not pull $image_name:$image_tag from $mirror or $canonical_registry." >&2
  return 1
}

check_local_health() {
  local body
  body="$(curl -fsS --connect-timeout 5 --max-time 15 \
    http://127.0.0.1:8080/actuator/health)" || return 1
  python3 -c 'import json, sys; sys.exit(0 if json.load(sys.stdin).get("status") == "UP" else 1)' \
    <<<"$body"
}

# The app rejects tokens whose issuer differs from KEYCLOAK_ISSUER_URI, so read
# the discovery document over the container network and compare it with the
# app's own expectation instead of depending on public DNS/TLS.
check_oidc_discovery() {
  local endpoint body
  endpoint="$(compose port keycloak 8080 2>/dev/null | head -n1)"
  if [[ -z "$endpoint" ]]; then
    echo "The Keycloak published port could not be resolved." >&2
    return 1
  fi
  body="$(curl -fsS --connect-timeout 5 --max-time 15 \
    "http://$endpoint/realms/triagedeck/.well-known/openid-configuration")" || return 1
  python3 -c '
import json, sys
expected = sys.argv[1]
issuer = json.load(sys.stdin).get("issuer")
if issuer != expected:
    print(f"OIDC issuer mismatch: {issuer!r} != {expected!r}", file=sys.stderr)
    sys.exit(1)
' "$issuer_expectation" <<<"$body"
}

# Public reachability is advisory: an unfiled domain on a mainland host can be
# blocked by the provider, which must not roll back an otherwise healthy deploy.
report_public_status() {
  local body
  if body="$(curl -fsS --connect-timeout 5 --max-time 15 \
      https://app.kevivian.com/actuator/health)"; then
    echo "[public] app health: $body"
  else
    echo "[public] WARN: https://app.kevivian.com/actuator/health is unreachable from this host." >&2
  fi
  if body="$(curl -fsS --connect-timeout 5 --max-time 15 \
      https://app.kevivian.com/realms/triagedeck/.well-known/openid-configuration)"; then
    echo "[public] OIDC discovery reachable."
  else
    echo "[public] WARN: https://app.kevivian.com OIDC discovery is unreachable from this host." >&2
  fi
}

wait_for_health() {
  local attempt
  for attempt in {1..12}; do
    if check_local_health && check_oidc_discovery; then
      return 0
    fi
    sleep 5
  done
  echo "Local app health or in-cluster OIDC discovery did not pass." >&2
  return 1
}

cleanup_stage() {
  rm -f -- \
    "$stage_dir/docker-compose.yml" \
    "$stage_dir/compose.server.yml" \
    "$stage_dir/deploy-server.sh" \
    "$stage_dir/triagedeck-deploy" \
    "$stage_dir/$keycloak_patch_rel" \
    "$stage_dir/$guest_patch_rel"
  rmdir -- "$stage_dir/keycloak" 2>/dev/null || true
  rmdir -- "$stage_dir"
}

# Rebuild the compose command with the file set the previous containers were
# created from, plus an override that pins the previous image. This makes the
# rollback restore the runtime configuration, not just the image tag.
use_previous_compose_files() {
  local recorded="${1:-}"
  local path
  local -a files=() paths=()
  if [[ -n "$recorded" ]]; then
    IFS=',' read -r -a paths <<<"$recorded"
    for path in "${paths[@]}"; do
      if [[ ! -f "$path" ]]; then
        return 1
      fi
      files+=(-f "$path")
    done
  fi
  if (( ${#files[@]} == 0 )); then
    files=("${default_compose_files[@]}")
  fi
  files+=(-f "$backup_dir/rollback-image.yml")
  active_compose_files=("${files[@]}")
}

# Keycloak 升级会执行不可逆的 DB schema 迁移，而自动回滚只回镜像、不回数据库。
# 因此升级前先做一次逻辑备份；失败只告警不阻断（恢复步骤见 docs/ops/cd-deployment.md）。
keycloak_backup_dir="$deploy_dir/backups"
keycloak_backup_keep=10

backup_keycloak_db() {
  local stamp target partial
  local -a stale
  if [[ -z "$(compose ps -q postgres 2>/dev/null)" ]]; then
    echo "[backup] postgres container is not running; skipping Keycloak database backup." >&2
    return 0
  fi
  if ! mkdir -p -- "$keycloak_backup_dir"; then
    echo "[backup] WARN: cannot create $keycloak_backup_dir; Keycloak database backup skipped." >&2
    return 0
  fi
  stamp="$(date -u +%Y%m%dT%H%M%SZ)"
  target="$keycloak_backup_dir/keycloak-$stamp.dump"
  partial="$target.part"
  if ! compose exec -T postgres pg_dump -U triagedeck -Fc keycloak >"$partial" 2>/dev/null; then
    echo "[backup] WARN: pg_dump failed; continuing without a Keycloak database backup." >&2
    rm -f -- "$partial"
    return 0
  fi
  if [[ ! -s "$partial" ]]; then
    echo "[backup] WARN: pg_dump produced an empty file; continuing without a backup." >&2
    rm -f -- "$partial"
    return 0
  fi
  chmod 600 -- "$partial"
  mv -f -- "$partial" "$target"
  echo "[backup] Keycloak database dumped to $target"
  mapfile -t stale < <(ls -1t -- "$keycloak_backup_dir"/keycloak-*.dump 2>/dev/null || true)
  for old in "${stale[@]:$keycloak_backup_keep}"; do
    rm -f -- "$old"
  done
  return 0
}

restore_previous_state() {
  local file
  for file in "${managed_files[@]}"; do
    if [[ -f "$backup_dir/$file" ]]; then
      install_atomic 644 "$backup_dir/$file" "$deploy_dir/$file"
    fi
  done
  if [[ -f "$backup_dir/$keycloak_patch_rel" ]]; then
    install_atomic 644 "$backup_dir/$keycloak_patch_rel" "$deploy_dir/$keycloak_patch_rel"
  fi
  if [[ -f "$backup_dir/$guest_patch_rel" ]]; then
    install_atomic 644 "$backup_dir/$guest_patch_rel" "$deploy_dir/$guest_patch_rel"
  fi
  if ! set_image_tag "$rollback_tag"; then
    return 1
  fi
  if ! use_previous_compose_files "$previous_config_files"; then
    echo "The previous Compose file set is unavailable; using the standard files." >&2
    active_compose_files=("${default_compose_files[@]}" -f "$backup_dir/rollback-image.yml")
  fi
  if ! compose config --quiet; then
    echo "The restored Compose configuration is invalid." >&2
    return 1
  fi
  if ! refresh_issuer_expectation; then
    return 1
  fi
  if ! compose up -d --wait --wait-timeout 420 postgres keycloak kafka redis app; then
    echo "The previous containers could not be restored." >&2
    return 1
  fi
  if [[ -f "$deploy_dir/$keycloak_patch_rel" ]]; then
    compose --profile init run --rm --no-deps keycloak-init || true
  fi
  if ! wait_for_health; then
    echo "The previous deployment was restored, but health checks still fail." >&2
    return 1
  fi
}

on_exit() {
  local status="$?"
  trap - EXIT
  if (( status == 0 )); then
    if ! cleanup_stage; then
      echo "Deployment passed, but the staging directory could not be cleaned up." >&2
      exit 1
    fi
    exit 0
  fi
  if (( deployment_started == 1 )); then
    echo "Deployment failed; restoring the previous image and Compose configuration." >&2
    if ! restore_previous_state; then
      echo "Automatic rollback did not complete successfully." >&2
      exit 1
    fi
    echo "Previous image and Compose configuration restored; health checks passed." >&2
  fi
  exit "$status"
}
trap on_exit EXIT

deployment_started=1
set_image_tag "$image_tag"
if ! compose config --quiet; then
  echo "The new server Compose configuration is invalid." >&2
  exit 1
fi
refresh_issuer_expectation || exit 1
refresh_image_name || exit 1
if docker image inspect "$image_name:$image_tag" >/dev/null 2>&1; then
  echo "Image $image_name:$image_tag is already present locally; skipping registry digest verification."
else
  verify_published_digest || exit 1
fi
ensure_app_image || exit 1
backup_keycloak_db
compose up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
compose run --rm kafka-init
# 客户端回调/属性以 keycloak/triagedeck-spa-client.patch.json 为准：
# --import-realm 只在 realm 不存在时导入，已存在的 realm 必须显式同步；
# keycloak-init 同时幂等创建游客只读客户端与 guest 账号。
if [[ -f "$deploy_dir/$keycloak_patch_rel" || -f "$deploy_dir/$guest_patch_rel" ]]; then
  compose --profile init run --rm --no-deps keycloak-init
else
  echo "[keycloak] client patch files missing; skipping client config sync." >&2
fi
wait_for_health
report_public_status || true

echo "Deployed image $image_name:$image_tag; local health and in-cluster OIDC issuer checks passed."
