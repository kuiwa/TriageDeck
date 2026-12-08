#!/usr/bin/env bash
# 幂等应用 GitHub 侧设置：允许 auto-merge、squash-only、自动删分支，
# 并把默认分支 ruleset 改为「必需 PR + 必需检查 test + 分支需最新」。
#
# 前置：
#   brew install gh
#   gh auth login -s repo,admin:org   # 或具备 Administration: write 的 PAT
#
# 用法：
#   ./scripts/apply-github-settings.sh --dry-run   # 打印请求体，不改任何设置
#   ./scripts/apply-github-settings.sh             # 实际应用
#
# 说明：脚本只使用本机 gh 的登录态，不接收、不回显任何 token。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

DRY_RUN=0
RULESET_NAME="protect-default"
REQUIRED_CHECK="test"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=1; shift ;;
    --ruleset) RULESET_NAME="${2:?--ruleset needs a value}"; shift 2 ;;
    --check)   REQUIRED_CHECK="${2:?--check needs a value}"; shift 2 ;;
    -h|--help) sed -n '2,14p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

repo="${GH_REPO:-}"
if [[ -z "$repo" ]]; then
  repo="$(git remote get-url origin \
    | sed -E 's#^git@github\.com:#https://github.com/#; s#^https://github\.com/##; s#\.git$##; s#/$##')"
fi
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
  echo "[dry-run] PUT/POST ruleset '$RULESET_NAME'"
  cat "$ruleset_body"
  echo "[dry-run] no changes applied"
  exit 0
fi

if ! command -v gh >/dev/null 2>&1; then
  echo "gh CLI not found: brew install gh && gh auth login -s repo,admin:org" >&2
  exit 1
fi
if ! gh auth status >/dev/null 2>&1; then
  echo "gh is not authenticated: gh auth login -s repo,admin:org" >&2
  exit 1
fi

echo "[settings] PATCH repos/$repo"
gh api -X PATCH "repos/$repo" --input "$repo_body" >/dev/null

ruleset_id="$(gh api "repos/$repo/rulesets" \
  --jq ".[] | select(.name == \"${RULESET_NAME}\") | .id" | head -n1)"

if [[ -n "$ruleset_id" ]]; then
  echo "[settings] update ruleset '$RULESET_NAME' (id=$ruleset_id)"
  gh api -X PUT "repos/$repo/rulesets/$ruleset_id" --input "$ruleset_body" >/dev/null
else
  echo "[settings] create ruleset '$RULESET_NAME'"
  gh api -X POST "repos/$repo/rulesets" --input "$ruleset_body" >/dev/null
fi

echo "[settings] current repo flags:"
gh api "repos/$repo" \
  --jq '{allow_auto_merge, allow_squash_merge, allow_merge_commit, allow_rebase_merge, delete_branch_on_merge}'
echo "[settings] current rulesets:"
gh api "repos/$repo/rulesets" \
  --jq '.[] | select(.name == "'"$RULESET_NAME"'") | {id, name, enforcement}'
echo "[settings] done. Verify with: gh api repos/$repo/rulesets"
