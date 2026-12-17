#!/usr/bin/env bash
# 带重试的 git push（本机到 Gitee 主仓；GitHub 仅作备用远端）。
#
# 用法：
#   ./scripts/git-push.sh                       # 推送当前分支到 origin（Gitee，首次自动 -u）
#   ./scripts/git-push.sh my-branch             # 推送指定分支
#   ./scripts/git-push.sh --remote github       # 显式推送 GitHub 备用远端
#   ./scripts/git-push.sh --all                 # 先推 origin，再尽力同步 github（GitHub 失败只告警）
#   ./scripts/git-push.sh --force-with-lease    # 改写已推送的提交（amend 后）
#   ./scripts/git-push.sh --tries 5 --delay 8   # 5 次尝试，首次等待 8s（指数退避，上限 60s）
#
# 退出码：最后一次尝试的退出码（全部失败时非 0），便于 CI / 脚本判断。
set -uo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

TRIES=4
DELAY=5
MAX_DELAY=60
REMOTE="origin"
ALL_REMOTES=0
BRANCH=""
FORCE_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tries)   TRIES="${2:?--tries needs a value}"; shift 2 ;;
    --delay)   DELAY="${2:?--delay needs a value}"; shift 2 ;;
    --remote)  REMOTE="${2:?--remote needs a value}"; shift 2 ;;
    --all)     ALL_REMOTES=1; shift ;;
    --force-with-lease) FORCE_ARGS=(--force-with-lease); shift ;;
    -h|--help) sed -n '2,12p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "unknown option: $1" >&2; exit 2 ;;
    *)  BRANCH="$1"; shift ;;
  esac
done

if ! [[ "$TRIES" =~ ^[0-9]+$ ]] || (( TRIES < 1 )); then
  echo "--tries must be a positive integer" >&2
  exit 2
fi
if ! [[ "$DELAY" =~ ^[0-9]+$ ]]; then
  echo "--delay must be a non-negative integer" >&2
  exit 2
fi

BRANCH="${BRANCH:-$(git symbolic-ref --short HEAD)}"

push_to_remote() {
  local remote="$1"
  local upstream refspec
  local -a set_upstream=()
  local attempt wait status

  # 已跟踪远程分支就不再传 -u；否则首次推送需要建立跟踪关系。
  upstream="$(git rev-parse --abbrev-ref --symbolic-full-name "@{u}" 2>/dev/null || true)"
  if [[ -n "$upstream" ]]; then
    set_upstream=()
  else
    set_upstream=(-u)
  fi
  refspec="$BRANCH"

  attempt=1
  wait="$DELAY"
  while :; do
    echo "[push] $remote attempt $attempt/$TRIES: git push $remote $refspec ${FORCE_ARGS[*]:-}" >&2
    git push "${FORCE_ARGS[@]}" "${set_upstream[@]}" "$remote" "$refspec"
    status=$?
    if (( status == 0 )); then
      echo "[push] $remote ok" >&2
      return 0
    fi
    if (( attempt >= TRIES )); then
      echo "[push] $remote failed after $TRIES attempts (exit $status)" >&2
      return "$status"
    fi
    echo "[push] $remote retrying in ${wait}s (network timeout / empty reply?)" >&2
    sleep "$wait"
    attempt=$(( attempt + 1 ))
    wait=$(( wait * 2 > MAX_DELAY ? MAX_DELAY : wait * 2 ))
  done
}

if (( ALL_REMOTES == 1 )); then
  push_to_remote origin || exit $?
  if ! push_to_remote github; then
    echo "[push] WARN: backup remote github failed; Gitee origin push succeeded." >&2
  fi
  exit 0
fi

push_to_remote "$REMOTE"
