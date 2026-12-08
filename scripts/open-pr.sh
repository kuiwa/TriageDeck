#!/usr/bin/env bash
# 推送当前分支并创建 PR，可选开启 squash auto-merge。
#
# 用法：
#   ./scripts/open-pr.sh                      # 推送当前分支并创建 PR（打 automerge 标签）
#   ./scripts/open-pr.sh --auto               # 创建后立即开启 auto-merge（CI 通过后自动合并）
#   ./scripts/open-pr.sh --no-label           # 不打 automerge 标签（不参与自动合并）
#   ./scripts/open-pr.sh --base develop       # 指定目标分支
#   ./scripts/open-pr.sh --dry-run            # 只打印将执行的命令
#
# 约定：分支不能是 main/develop；工作区必须干净；PR 标题默认取最后一次提交的标题。
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BASE_BRANCH="main"
LABEL="automerge"
AUTO=0
DRY_RUN=0
TITLE=""
BODY=""

usage() {
  sed -n '2,12p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --base)     BASE_BRANCH="${2:?--base needs a value}"; shift 2 ;;
    --label)    LABEL="${2:?--label needs a value}"; shift 2 ;;
    --no-label) LABEL=""; shift ;;
    --auto)     AUTO=1; shift ;;
    --dry-run)  DRY_RUN=1; shift ;;
    --title)    TITLE="${2:?--title needs a value}"; shift 2 ;;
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

if (( ! DRY_RUN )); then
  if ! command -v gh >/dev/null 2>&1; then
    cat >&2 <<'EOF'
gh CLI not found. Install and authenticate first:
  brew install gh
  gh auth login -s repo,workflow
EOF
    exit 1
  fi
  if ! gh auth status >/dev/null 2>&1; then
    echo "gh is not authenticated: run 'gh auth login -s repo,workflow'" >&2
    exit 1
  fi
fi

TITLE_GIVEN="$TITLE"
TITLE="${TITLE:-$(git log -1 --format='%s')}"

run ./scripts/git-push.sh "$branch"

if (( ! DRY_RUN )) && gh pr view "$branch" --json number >/dev/null 2>&1; then
  echo "[pr] PR already exists for branch '$branch'" >&2
else
  create_args=(pr create --base "$BASE_BRANCH" --head "$branch")
  # --fill 不能与 --title/--body 同时使用，所以只有“完全没指定标题和正文”时才用 --fill。
  if [[ -n "$TITLE_GIVEN" || -n "$BODY" ]]; then
    create_args+=(--title "$TITLE")
    if [[ -n "$BODY" ]]; then
      create_args+=(--body "$BODY")
    else
      create_args+=(--body "")
    fi
  else
    create_args+=(--fill)
  fi
  if [[ -n "$LABEL" ]]; then
    create_args+=(--label "$LABEL")
  fi
  run gh "${create_args[@]}"
fi

if (( AUTO )); then
  run gh pr merge "$branch" --auto --squash --delete-branch
  cat >&2 <<'EOF'
[pr] auto-merge requested. It only waits for checks that the ruleset marks as required;
     if 'test' is not required, the PR may merge immediately.
EOF
fi
