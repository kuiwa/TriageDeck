#!/usr/bin/env bash
# 推送当前分支并创建 PR，可选开启 squash auto-merge。
# 无需安装 gh：有 gh 时用 gh 的登录态，没有则用 curl + PAT（见 scripts/lib/github-api.sh）。
#
# 用法：
#   ./scripts/open-pr.sh                      # 推送当前分支并创建 PR（打 automerge 标签）
#   ./scripts/open-pr.sh --auto               # 创建后立即开启 auto-merge（CI 通过后自动合并）
#   ./scripts/open-pr.sh --no-label           # 不打 automerge 标签（不参与自动合并）
#   ./scripts/open-pr.sh --base develop       # 指定目标分支
#   ./scripts/open-pr.sh --dry-run            # 只打印将执行的操作，不推送也不调 API
#
# Token（任选其一）：
#   export GH_TOKEN=<classic PAT, repo scope>
#   printf '%s' <token> > ~/.config/triagedeck/github-token && chmod 600 ~/.config/triagedeck/github-token
#
# 约定：分支不能是 main/develop；工作区必须干净；PR 标题默认取最后一次提交的标题。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=scripts/lib/github-api.sh
source "$REPO_ROOT/scripts/lib/github-api.sh"

BASE_BRANCH="main"
LABEL="automerge"
AUTO=0
DRY_RUN=0
TITLE=""
TITLE_GIVEN=0
BODY=""

usage() {
  sed -n '2,20p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --base)     BASE_BRANCH="${2:?--base needs a value}"; shift 2 ;;
    --label)    LABEL="${2:?--label needs a value}"; shift 2 ;;
    --no-label) LABEL=""; shift ;;
    --auto)     AUTO=1; shift ;;
    --dry-run)  DRY_RUN=1; shift ;;
    --title)    TITLE="${2:?--title needs a value}"; TITLE_GIVEN=1; shift 2 ;;
    --body)     BODY="${2:?--body needs a value}"; shift 2 ;;
    -h|--help)  usage; exit 0 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

run() {
  if (( DRY_RUN )); then
    printf '[dry-run] %s\n' "$*"
  else
    "$@"
  fi
}

branch="$(git symbolic-ref --short HEAD 2>/dev/null || true)"
if [[ -z "$branch" ]]; then
  echo "detached HEAD: switch to a feature branch first" >&2
  exit 1
fi
case "$branch" in
  main|master|develop)
    echo "refusing to open a PR from protected branch '$branch'; use a feature branch" >&2
    exit 1 ;;
esac
if [[ "$branch" == "$BASE_BRANCH" ]]; then
  echo "current branch equals base branch '$BASE_BRANCH'" >&2
  exit 1
fi
if [[ -n "$(git status --porcelain)" ]]; then
  echo "working tree is dirty: commit or stash changes first" >&2
  git status --short >&2
  exit 1
fi

repo="${GH_REPO:-$(gh_api_repo_slug)}"
if [[ ! "$repo" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
  echo "cannot resolve owner/repo from origin; set GH_REPO=owner/repo" >&2
  exit 1
fi
owner="${repo%%/*}"

TITLE="${TITLE:-$(git log -1 --format='%s')}"

run ./scripts/git-push.sh "$branch"

if (( DRY_RUN )); then
  echo "[dry-run] GET  repos/$repo/pulls?head=$owner:$branch&state=open"
  echo "[dry-run] POST repos/$repo/pulls  {title: $TITLE, head: $branch, base: $BASE_BRANCH}"
  [[ -n "$LABEL" ]] && echo "[dry-run] POST repos/$repo/issues/<number>/labels  {labels: [$LABEL]}"
  if (( AUTO )); then
    echo "[dry-run] GraphQL enablePullRequestAutoMerge(mergeMethod: SQUASH)"
    cat >&2 <<'EOF'
[pr] auto-merge requested. It only waits for checks that the ruleset marks as required;
     if 'test' is not required, the PR may merge immediately.
EOF
  fi
  exit 0
fi

existing="$(gh_api_call GET "repos/$repo/pulls?head=$owner:$branch&state=open&per_page=1")"
existing="$(printf '%s' "$existing" | tr -d '\n ' )"
if [[ "$existing" != "[]" && -n "$existing" ]]; then
  number="$(printf '%s' "$existing" | sed -n 's/.*"number":[[:space:]]*\([0-9][0-9]*\).*/\1/p' | head -n1)"
  echo "[pr] PR #$number already exists for branch '$branch'" >&2
else
  payload="$(mktemp)"
  printf '{"title":"%s","head":"%s","base":"%s","body":"%s"}' \
    "$(gh_api_json_escape "$TITLE")" "$branch" "$BASE_BRANCH" "$(gh_api_json_escape "$BODY")" >"$payload"
  created="$(gh_api_call POST "repos/$repo/pulls" "$payload")"
  rm -f "$payload"
  number="$(printf '%s' "$created" | sed -n 's/.*"number":[[:space:]]*\([0-9][0-9]*\).*/\1/p' | head -n1)"
  echo "[pr] created #$number: $(printf '%s' "$created" | sed -n 's/.*"html_url":[[:space:]]*"\([^"]*\)".*/\1/p' | head -n1)" >&2
fi

if [[ -n "$number" && -n "$LABEL" ]]; then
  label_payload="$(mktemp)"
  printf '{"labels":["%s"]}' "$(gh_api_json_escape "$LABEL")" >"$label_payload"
  gh_api_call POST "repos/$repo/issues/$number/labels" "$label_payload" >/dev/null
  rm -f "$label_payload"
  echo "[pr] label '$LABEL' ensured on PR #$number" >&2
fi

if [[ -z "${number:-}" ]]; then
  echo "[pr] could not resolve PR number; skip auto-merge" >&2
  exit 1
fi

if (( AUTO )); then
  pr_json="$(gh_api_call GET "repos/$repo/pulls/$number")"
  node_id="$(printf '%s' "$pr_json" | sed -n 's/.*"node_id":[[:space:]]*"\([^"]*\)".*/\1/p' | head -n1)"
  if [[ -z "$node_id" ]]; then
    echo "[pr] could not resolve PR node_id; skip auto-merge" >&2
    exit 1
  fi
  auto_merge_flat="$(printf '%s' "$pr_json" | tr -d ' \n\t')"
  if [[ "$auto_merge_flat" == *'"auto_merge":{'* ]]; then
    echo "[pr] auto-merge already enabled for PR #$number" >&2
  else
    gh_api_graphql \
      "{\"id\":\"$node_id\",\"method\":\"SQUASH\"}" \
      'mutation($id: ID!, $method: PullRequestMergeMethod!) { enablePullRequestAutoMerge(input: {pullRequestId: $id, mergeMethod: $method}) { pullRequest { number } } }' \
      >/dev/null
    echo "[pr] auto-merge (squash) enabled for PR #$number" >&2
  fi
  cat >&2 <<'EOF'
[pr] auto-merge requested. It only waits for checks that the ruleset marks as required;
     if 'test' is not required, the PR may merge immediately.
EOF
fi
