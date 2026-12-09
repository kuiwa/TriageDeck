#!/usr/bin/env bash
# 幂等应用 GitHub 侧设置：允许 auto-merge、squash-only、自动删分支，
# 并把默认分支 ruleset 改为「必需 PR + 必需检查 test + 分支需最新」。
#
# 不需要 gh：有 gh 时用它的登录态，没有则用 curl + PAT（见 scripts/lib/github-api.sh）。
# 需要仓库 admin 权限。
#
# 用法：
#   ./scripts/apply-github-settings.sh --dry-run   # 只打印请求体，不改任何设置
#   ./scripts/apply-github-settings.sh             # 实际应用
#   GH_TOKEN=<PAT> ./scripts/apply-github-settings.sh
#
# 说明：token 只放进 Authorization 头，不打印、不落盘；也可放在
#       ~/.config/triagedeck/github-token（chmod 600）。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=scripts/lib/github-api.sh
source "$REPO_ROOT/scripts/lib/github-api.sh"

DRY_RUN=0
RULESET_NAME="protect-default"
REQUIRED_CHECK="test"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=1; shift ;;
    --ruleset) RULESET_NAME="${2:?--ruleset needs a value}"; shift 2 ;;
    --check)   REQUIRED_CHECK="${2:?--check needs a value}"; shift 2 ;;
    -h|--help) sed -n '2,18p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

repo="${GH_REPO:-$(gh_api_repo_slug)}"
if [[ ! "$repo" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
  echo "cannot resolve owner/repo from origin; set GH_REPO=owner/repo" >&2
  exit 1
fi

repo_body="$(mktemp)"
ruleset_body="$(mktemp)"
trap 'rm -f "$repo_body" "$ruleset_body"' EXIT

cat >"$repo_body" <<'JSON'
{
  "allow_auto_merge": true,
  "allow_squash_merge": true,
  "allow_merge_commit": false,
  "allow_rebase_merge": false,
  "delete_branch_on_merge": true
}
JSON

cat >"$ruleset_body" <<JSON
{
  "name": "${RULESET_NAME}",
  "target": "branch",
  "enforcement": "active",
  "conditions": {
    "ref_name": {
      "include": ["~DEFAULT_BRANCH"],
      "exclude": []
    }
  },
  "rules": [
    { "type": "deletion" },
    { "type": "non_fast_forward" },
    {
      "type": "pull_request",
      "parameters": {
        "required_approving_review_count": 0,
        "dismiss_stale_reviews_on_push": true,
        "require_code_owner_review": false,
        "require_last_push_approval": false,
        "required_review_thread_resolution": true,
        "allowed_merge_methods": ["squash"]
      }
    },
    {
      "type": "required_status_checks",
      "parameters": {
        "strict_required_status_checks_policy": true,
        "do_not_enforce_on_create": false,
        "required_status_checks": [
          { "context": "${REQUIRED_CHECK}" }
        ]
      }
    }
  ]
}
JSON

if (( DRY_RUN )); then
  echo "[dry-run] PATCH repos/$repo"
  cat "$repo_body"
  echo "[dry-run] GET   repos/$repo/rulesets"
  echo "[dry-run] PUT   repos/$repo/rulesets/<id>  (or POST if absent)"
  cat "$ruleset_body"
  echo "[dry-run] no changes applied"
  exit 0
fi

# 先确认 token 可用，避免半途失败只改了一半设置。
gh_api_call GET "repos/$repo" >/dev/null

echo "[settings] PATCH repos/$repo"
gh_api_call PATCH "repos/$repo" "$repo_body" >/dev/null

list="$(gh_api_call GET "repos/$repo/rulesets?per_page=100")"
compact="$(printf '%s' "$list" | tr -d ' \n\t')"
ruleset_id="$(printf '%s' "$compact" \
  | sed -n "s/.*\"id\":\\([0-9][0-9]*\\),\"name\":\"${RULESET_NAME}\".*/\\1/p" | head -n1)"

if [[ -n "$ruleset_id" ]]; then
  echo "[settings] update ruleset '$RULESET_NAME' (id=$ruleset_id)"
  gh_api_call PUT "repos/$repo/rulesets/$ruleset_id" "$ruleset_body" >/dev/null
else
  echo "[settings] create ruleset '$RULESET_NAME'"
  created="$(gh_api_call POST "repos/$repo/rulesets" "$ruleset_body")"
  ruleset_id="$(printf '%s' "$created" | tr -d ' \n\t' \
    | sed -n 's/^{"id":\([0-9][0-9]*\).*/\1/p' | head -n1)"
fi

echo "[settings] verify:"
gh_api_call GET "repos/$repo" | grep -oE '"allow_auto_merge": *(true|false)' || true
gh_api_call GET "repos/$repo" | grep -oE '"delete_branch_on_merge": *(true|false)' || true
if [[ -n "${ruleset_id:-}" ]]; then
  gh_api_call GET "repos/$repo/rulesets/$ruleset_id" \
    | grep -oE '"enforcement": *"(active|evaluate|disabled)"' || true
fi
echo "[settings] done."
