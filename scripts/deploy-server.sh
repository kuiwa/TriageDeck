#!/usr/bin/env bash
set -Eeuo pipefail

image_tag="${1:?image tag is required}"
stage_dir="${2:?staging directory is required}"
deploy_dir="/opt/triagedeck"
env_file="$deploy_dir/.env"
image_name="ghcr.io/kuiwa/triagedeck"
rollback_tag="rollback"
deployment_started=0
backup_dir="$deploy_dir/.deploy-backup"
managed_files=(docker-compose.yml docker-compose.public.yml compose.server.yml)
default_compose_files=(-f docker-compose.yml -f docker-compose.public.yml -f compose.server.yml)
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
  docker compose "${active_compose_files[@]}" --profile kafka --profile redis "$@"
}

tag_count="$(awk '/^TRIAGEDECK_IMAGE_TAG=/{count++} END{print count+0}' "$env_file")"
if [[ "$tag_count" != "1" ]]; then
  echo "The server .env must contain exactly one TRIAGEDECK_IMAGE_TAG entry." >&2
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
container_id="$(compose ps -q app)"
if [[ -z "$container_id" ]]; then
  echo "An existing app container is required so a failed deployment can be rolled back." >&2
  exit 1
fi
previous_image_id="$(docker inspect --format='{{.Image}}' "$container_id")"
previous_config_files="$(docker inspect \
  --format='{{index .Config.Labels "com.docker.compose.project.config_files"}}' \
  "$container_id" 2>/dev/null || true)"
docker image tag "$previous_image_id" "$image_name:$rollback_tag"
cat > "$backup_dir/rollback-image.yml" <<EOF
services:
  app:
    image: $image_name:$rollback_tag
    build: !reset null
EOF

for file in "${managed_files[@]}"; do
  if [[ ! -f "$stage_dir/$file" ]]; then
    echo "Missing staged deployment file: $file" >&2
    exit 1
  fi
  install -m 644 "$stage_dir/$file" "$deploy_dir/$file"
done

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
      https://auth.kevivian.com/realms/triagedeck/.well-known/openid-configuration)"; then
    echo "[public] OIDC discovery reachable."
  else
    echo "[public] WARN: https://auth.kevivian.com OIDC discovery is unreachable from this host." >&2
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
    "$stage_dir/docker-compose.public.yml" \
    "$stage_dir/compose.server.yml" \
    "$stage_dir/deploy-server.sh"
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

restore_previous_state() {
  local file
  for file in "${managed_files[@]}"; do
    if [[ -f "$backup_dir/$file" ]]; then
      install -m 644 -- "$backup_dir/$file" "$deploy_dir/$file"
    fi
  done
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
compose pull app
compose up -d --wait --wait-timeout 420 postgres keycloak kafka redis app
compose run --rm kafka-init
wait_for_health
report_public_status || true

echo "Deployed image $image_name:$image_tag; local health and in-cluster OIDC issuer checks passed."
