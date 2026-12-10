#!/usr/bin/env bash
# 校验 Dockerfile 构建阶段把 settings.gradle.kts 里的每个 Gradle 模块目录都 COPY 进去了。
#
# 为什么需要：Dockerfile 是白名单式 COPY（不是 COPY . .），新增模块时很容易漏一行。
# 而「include 了但目录不存在」在 Gradle 8.x 里只告警不失败，根 build.gradle.kts 的
# subprojects 又会给它套上 java-library，于是镜像构建成功、模块却是空 jar：
# 编译与单测全绿，线上接口却 404（ADR-0034 §部署）。
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
settings="$root/settings.gradle.kts"
dockerfile="$root/Dockerfile"

[ -f "$settings" ] || { echo "missing $settings" >&2; exit 1; }
[ -f "$dockerfile" ] || { echo "missing $dockerfile" >&2; exit 1; }

# Dockerfile 里被 COPY 的源目录（每行形如 COPY [opts] <src> <dest>，取倒数第二个字段）
copied="$(awk '/^COPY /{print $(NF-1)}' "$dockerfile")"

# 目标目录本身或任一祖先目录被 COPY 即视为已进入镜像（例：COPY tools 覆盖 tools/device-simulator）
is_copied() {
    local dir="$1"
    while [ -n "$dir" ] && [ "$dir" != "." ] && [ "$dir" != "/" ]; do
        if printf '%s\n' "$copied" | grep -Fxq "$dir"; then
            return 0
        fi
        dir="$(dirname "$dir")"
    done
    return 1
}

status=0
while read -r project; do
    name="${project#:}"
    # settings.gradle.kts 允许用 projectDir 重映射目录（如 :device-simulator -> tools/device-simulator）
    dir="$(sed -nE "s|^project\(\":?${name}\"\)\.projectDir = file\(\"([^\"]+)\"\).*|\1|p" "$settings" | head -1)"
    [ -n "$dir" ] || dir="$name"

    if ! is_copied "$dir"; then
        echo "Dockerfile build stage is missing: COPY --chown=gradle:gradle ${dir} ${dir}  (Gradle project :${name})" >&2
        status=1
    fi
done < <(sed -nE 's/^include\("(:?[A-Za-z0-9_.-]+)"\).*/\1/p' "$settings")

if [ "$status" -ne 0 ]; then
    echo "缺少的模块目录不会进镜像：构建仍会成功，但该模块的 controller 不会出现在运行时（ADR-0034）。" >&2
fi
exit "$status"
