#!/usr/bin/env bash
# 清理 GHCR 上的旧镜像版本（ADR-0050 §0.3）：保留 latest、当前部署的 sha、最近 KEEP_TAG_COUNT 个 sha。
# 2026-12-16（ADR-0072）起镜像主链路改推腾讯云 TCR，本脚本仅保留为手动/历史备用，CD 不再调用。
#
# 用法：
#   GITHUB_TOKEN=... GITHUB_REPOSITORY_OWNER=kuiwa IMAGE_TAG=<sha> ./scripts/cleanup-ghcr-images.sh [--dry-run]
#
# 环境变量：
#   GH_TOKEN / GITHUB_TOKEN  访问 GitHub REST 的令牌（GH_TOKEN 优先；CD 默认用 GITHUB_TOKEN）
#   GITHUB_REPOSITORY_OWNER  仓库属主（个人账号用户名）
#   IMAGE_NAME               镜像名，默认 triagedeck
#   IMAGE_TAG                当前部署的 sha，永不删除
#   KEEP_TAG_COUNT           额外保留的 sha 版本数，默认 10
set -euo pipefail

DRY_RUN=0
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN=1
fi

TOKEN="${GH_TOKEN:-${GITHUB_TOKEN:-}}"
OWNER="${GITHUB_REPOSITORY_OWNER:-}"
IMAGE_NAME="${IMAGE_NAME:-triagedeck}"
CURRENT_TAG="${IMAGE_TAG:-}"
KEEP="${KEEP_TAG_COUNT:-10}"

if [[ -z "$TOKEN" || -z "$OWNER" ]]; then
  echo "[ghcr-cleanup] 跳过：缺少 GH_TOKEN/GITHUB_TOKEN 或 GITHUB_REPOSITORY_OWNER"
  exit 0
fi
if ! command -v jq >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  echo "[ghcr-cleanup] 跳过：缺少 curl 或 jq"
  exit 0
fi
if ! [[ "$KEEP" =~ ^[0-9]+$ ]]; then
  KEEP=10
fi

api_get() {
  curl -sS -H "Authorization: Bearer $TOKEN" \
    -H "Accept: application/vnd.github+json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    "$1"
}

api_delete() {
  curl -sS -o /dev/null -w "%{http_code}" -X DELETE \
    -H "Authorization: Bearer $TOKEN" \
    -H "Accept: application/vnd.github+json" \
    -H "X-GitHub-Api-Version: 2022-11-28" \
    "$1"
}

# 个人账号：PAT/GITHUB_TOKEN 可能只允许 /user；公开包可走 /users/{owner}。逐个尝试。
PREFIX=""
for candidate in "/user" "/users/$OWNER"; do
  url="https://api.github.com${candidate}/packages/container/${IMAGE_NAME}/versions?per_page=1"
  code="$(curl -sS -o /dev/null -w "%{http_code}" -H "Authorization: Bearer $TOKEN" \
    -H "Accept: application/vnd.github+json" "$url" || true)"
  if [[ "$code" == "200" ]]; then
    PREFIX="$candidate"
    break
  fi
done
if [[ -z "$PREFIX" ]]; then
  echo "[ghcr-cleanup] 无法读取包版本（需要 packages:read / 管理员权限），跳过清理"
  exit 0
fi

all_json="[]"
for page in $(seq 1 50); do
  body="$(api_get "https://api.github.com${PREFIX}/packages/container/${IMAGE_NAME}/versions?per_page=100&page=${page}")"
  count="$(printf '%s' "$body" | jq 'length' 2>/dev/null || echo 0)"
  if [[ "$count" == "0" ]]; then
    break
  fi
  all_json="$(jq -c --argjson page "$body" '. + $page' <<<"$all_json")"
  if [[ "$count" -lt 100 ]]; then
    break
  fi
done

sorted="$(jq -c 'sort_by(.created_at) | reverse' <<<"$all_json")"
total="$(jq 'length' <<<"$sorted")"
kept_sha=0
deleted=0
failed=0

while IFS=$'\t' read -r id tags created; do
  [[ -z "$id" ]] && continue
  keep=0
  IFS=' ' read -r -a tag_array <<<"$tags"
  for tag in "${tag_array[@]}"; do
    if [[ "$tag" == "latest" || ( -n "$CURRENT_TAG" && "$tag" == "$CURRENT_TAG" ) ]]; then
      keep=1
    fi
  done
  if [[ "$keep" == "0" ]]; then
    has_sha_tag=0
    for tag in "${tag_array[@]}"; do
      if [[ -n "$tag" ]]; then
        has_sha_tag=1
      fi
    done
    if [[ "$has_sha_tag" == "1" && "$kept_sha" -lt "$KEEP" ]]; then
      keep=1
      kept_sha=$((kept_sha + 1))
    fi
  fi
  if [[ "$keep" == "1" ]]; then
    continue
  fi
  if [[ "$DRY_RUN" == "1" ]]; then
    echo "[ghcr-cleanup] would delete id=$id tags=${tags:-<none>} created=$created"
    deleted=$((deleted + 1))
    continue
  fi
  code="$(api_delete "https://api.github.com${PREFIX}/packages/container/${IMAGE_NAME}/versions/${id}" || echo 000)"
  if [[ "$code" =~ ^2 ]]; then
    echo "[ghcr-cleanup] deleted id=$id tags=${tags:-<none>} created=$created"
    deleted=$((deleted + 1))
  else
    echo "[ghcr-cleanup] WARN delete failed id=$id status=$code"
    failed=$((failed + 1))
  fi
done < <(jq -r '.[] | [(.id|tostring), ((.metadata.container.tags // []) | join(" ")), .created_at] | @tsv' <<<"$sorted")

echo "[ghcr-cleanup] total=$total deleted=$deleted failed=$failed kept_sha=$kept_sha dry_run=$DRY_RUN"
exit 0
