#!/usr/bin/env bash
# 把服务器运行目录 /opt/triagedeck 的 git 工作树对齐到 origin/main。
# 国内托管迁移后服务器应配置 origin -> https://gitee.com/altitude2021/TriageDeck.git，
# GitHub 仅保留为备用远端 github。
#
#   ./scripts/sync-server-repo.sh            # 默认 /opt/triagedeck
#   ./scripts/sync-server-repo.sh /some/dir
#
# 只动 git（fetch + fast-forward）：不碰 .env、不碰容器、不重建镜像。
# CD 只下发 docker-compose.yml / compose.server.yml（属主 deploy），不会移动 git HEAD，
# 所以每次 CD 之后服务器 HEAD 会落后于 main；运行本脚本即可对齐。
set -euo pipefail

DEPLOY_DIR="${1:-/opt/triagedeck}"
cd "$DEPLOY_DIR"
GIT=(git -c "safe.directory=$DEPLOY_DIR")

[[ -f .env ]] || { echo "不是部署目录（缺少 .env）：$DEPLOY_DIR" >&2; exit 1; }

echo "[sync] fetch origin main"
"${GIT[@]}" fetch --prune origin main

current="$("${GIT[@]}" rev-parse --abbrev-ref HEAD)"
if [[ $current != main ]]; then
  echo "[sync] 当前分支 $current → 切到 main（跟踪 origin/main）"
  "${GIT[@]}" checkout -B main origin/main
else
  if ! "${GIT[@]}" merge --ff-only origin/main; then
    cat >&2 <<'EOF'
[sync] 快进失败。最常见原因：CD 刚改过 compose.server.yml / docker-compose.yml
       （属主 deploy），当前用户没有写权限。等 CD 部署完成后再重跑本脚本。
EOF
    exit 1
  fi
fi

"${GIT[@]}" branch --set-upstream-to=origin/main main >/dev/null 2>&1 || true
echo "[sync] HEAD: $("${GIT[@]}" log --oneline -1)"
"${GIT[@]}" status -sb
