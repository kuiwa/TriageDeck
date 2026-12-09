#!/usr/bin/env bash
# GitHub API 帮助函数：优先用 `gh`，没有 `gh` 时退回 curl + PAT。
#
# Token 解析顺序（不会回显 token）：
#   1. $GH_TOKEN  2. $GITHUB_TOKEN
#   3. `gh auth token`（若已安装并登录）
#   4. ${XDG_CONFIG_HOME:-~/.config}/triagedeck/github-token（权限须为 600）
#
# 用法（在脚本里 source）：
#   source "$REPO_ROOT/scripts/lib/github-api.sh"
#   gh_api_call GET  "repos/OWNER/REPO/pulls?state=open"
#   gh_api_call POST "repos/OWNER/REPO/pulls" "$payload_file"

GH_API_URL="${GH_API_URL:-https://api.github.com}"
GH_API_VERSION="2022-11-28"

# 从 origin 解析 owner/repo；失败时输出空串。
gh_api_repo_slug() {
  local url
  url="$(git remote get-url origin 2>/dev/null || true)"
  printf '%s' "$url" \
    | sed -E 's#^git@github\.com:#https://github.com/#; s#^ssh://git@github\.com/##; s#^https://github\.com/##; s#\.git$##; s#/$##'
}

gh_api_token() {
  if [[ -n "${GH_TOKEN:-}" ]]; then printf '%s' "$GH_TOKEN"; return 0; fi
  if [[ -n "${GITHUB_TOKEN:-}" ]]; then printf '%s' "$GITHUB_TOKEN"; return 0; fi
  if command -v gh >/dev/null 2>&1 && gh auth status >/dev/null 2>&1; then
    gh auth token
    return 0
  fi
  local file="${XDG_CONFIG_HOME:-$HOME/.config}/triagedeck/github-token"
  if [[ -f "$file" ]]; then
    local perms
    perms="$(stat -f '%Lp' "$file" 2>/dev/null || stat -c '%a' "$file" 2>/dev/null || true)"
    if [[ -n "$perms" ]] && (( (8#$perms & 8#077) != 0 )); then
      echo "token file $file is readable by group/others; run: chmod 600 '$file'" >&2
      return 1
    fi
    tr -d '[:space:]' <"$file"
    return 0
  fi
  cat >&2 <<'EOF'
No GitHub token found. Pick one of:
  export GH_TOKEN=<classic PAT, repo scope; ruleset settings also need repo admin>
  printf '%s' <token> > ~/.config/triagedeck/github-token && chmod 600 ~/.config/triagedeck/github-token
  # or install gh: gh auth login -s repo,admin:org
EOF
  return 1
}

gh_api_json_escape() {
  if command -v jq >/dev/null 2>&1; then
    printf '%s' "$1" | jq -Rs . | sed 's/^"//; s/"$//'
  else
    printf '%s' "$1" \
      | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g' \
      | awk 'NR==1 { printf "%s", $0; next } { printf "\\n%s", $0 }'
  fi
}

# gh_api_call METHOD PATH [JSON_FILE]
# 2xx：把响应体写到 stdout；否则把状态与响应片段写到 stderr 并返回 1。
gh_api_call() {
  local method="$1" path="$2" body="${3:-}"
  local url="${GH_API_URL}/${path#/}"
  local token out status
  token="$(gh_api_token)" || return 1
  out="$(mktemp)"
  local args=(-sS -o "$out" -w '%{http_code}' -X "$method"
    -H "Accept: application/vnd.github+json"
    -H "X-GitHub-Api-Version: ${GH_API_VERSION}"
    -H "Authorization: Bearer ${token}")
  [[ -n "$body" ]] && args+=(--data-binary "@${body}")
  status="$(curl "${args[@]}" "$url")" || {
    echo "GitHub API $method /$path failed: network error" >&2
    rm -f "$out"
    return 1
  }
  if [[ "$status" =~ ^2 ]]; then
    cat "$out"
    rm -f "$out"
    return 0
  fi
  echo "GitHub API $method /$path failed: HTTP $status" >&2
  head -c 500 "$out" >&2
  echo >&2
  if grep -q 'not accessible by personal access token' "$out" 2>/dev/null; then
    cat >&2 <<'HINT'
This token cannot perform the call. Required permissions:
  fine-grained PAT : Repository permissions -> Administration: Read and write
                     (+ Contents: Read and write, Pull requests: Read and write, Metadata: Read-only)
  classic PAT      : scope `repo` AND your account must be an admin of the repository
Repos are only visible to the token if you selected them under "Repository access".
HINT
  fi
  rm -f "$out"
  return 1
}

# gh_api_graphql VARIABLES_JSON QUERY
gh_api_graphql() {
  local variables="$1" query="$2"
  local token payload out status
  token="$(gh_api_token)" || return 1
  payload="$(mktemp)"
  out="$(mktemp)"
  printf '{"query":"%s","variables":%s}' \
    "$(gh_api_json_escape "$query")" "$variables" >"$payload"
  status="$(curl -sS -o "$out" -w '%{http_code}' -X POST "${GH_API_URL}/graphql" \
    -H "Accept: application/json" \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer ${token}" \
    --data-binary "@${payload}")" || {
    echo "GitHub GraphQL failed: network error" >&2
    rm -f "$payload" "$out"
    return 1
  }
  rm -f "$payload"
  if [[ "$status" =~ ^2 ]] && ! grep -q '"errors"' "$out"; then
    cat "$out"
    rm -f "$out"
    return 0
  fi
  echo "GitHub GraphQL failed: HTTP $status" >&2
  head -c 500 "$out" >&2
  echo >&2
  rm -f "$out"
  return 1
}

# gh_api_token_info：不打印 token，只打印登录身份、token 类型与经典 scope。
# 输出示例：
#   login=kuiwa token=classic scopes=repo,workflow
#   login=kuiwa token=fine-grained scopes=(n/a)
gh_api_token_info() {
  local token hdr status login scopes type
  token="$(gh_api_token)" || return 1
  hdr="$(mktemp)"
  status="$(curl -sS -o /dev/null -D "$hdr" -w '%{http_code}' "${GH_API_URL}/user" \
    -H "Accept: application/vnd.github+json" \
    -H "Authorization: Bearer ${token}")" || {
    echo "cannot reach ${GH_API_URL}" >&2
    rm -f "$hdr"
    return 1
  }
  if [[ ! "$status" =~ ^2 ]]; then
    echo "token rejected by ${GH_API_URL}/user (HTTP $status)" >&2
    rm -f "$hdr"
    return 1
  fi
  login="$(curl -sS "${GH_API_URL}/user" -H "Accept: application/vnd.github+json" \
    -H "Authorization: Bearer ${token}" \
    | sed -n 's/.*"login":[[:space:]]*"\([^"]*\)".*/\1/p' | head -n1)"
  scopes="$(tr -d '\r' <"$hdr" | sed -n 's/^[Xx]-[Oo][Aa]uth-[Ss]copes:[[:space:]]*\(.*\)$/\1/p' | head -n1)"
  rm -f "$hdr"
  if [[ -n "$scopes" ]]; then
    type="classic"
  else
    type="fine-grained"
    scopes="(n/a)"
  fi
  printf 'login=%s token=%s scopes=%s\n' "${login:-unknown}" "$type" "$scopes"
}

# gh_api_check_admin：确认 token 对 repos/OWNER/REPO 有 admin 权限。
# 成功返回 0 并打印 "admin=true"；否则打印说明并返回 1。
gh_api_check_admin() {
  local repo="$1" json
  json="$(gh_api_call GET "repos/$repo")" || return 1
  if printf '%s' "$json" | tr -d ' \n\t' | grep -q '"permissions":{[^}]*"admin":true'; then
    echo "admin=true"
    return 0
  fi
  cat >&2 <<'EOF'
Token is valid but lacks admin rights on this repository, so repository settings and
rulesets cannot be changed. Fix:
  fine-grained PAT -> Repository permissions -> Administration: Read and write
  classic PAT      -> scope `repo`, and your account must be an admin of the repo
  (also make sure the repository is selected under "Repository access")
EOF
  return 1
}
