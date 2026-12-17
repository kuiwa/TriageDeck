---
name: gitee-pipeline-monitor
description: 查看与轮询 Gitee Go 流水线的构建状态、阶段/任务结果与失败日志。当推送 Gitee main、等待 Gitee Go CI/CD、排查 Gitee Go 构建或部署失败时使用。
---

# Gitee Go 流水线监控

Gitee 官方 OpenAPI v5 **没有** Gitee Go 流水线接口，也没有现成 CLI 能查。不要浪费时间查 Swagger 或 `mcp-gitee`。
可行方式只有：**用已登录 Gitee 的浏览器 Cookie 调用 Gitee Go 内部 API**，或看浏览器页面。

## 1. 准备 Cookie（会话过期时重做）

Cookie 文件：`.local/gitee-cookie.txt`（已被 `.gitignore` 忽略，权限 600）。
**不要把 Cookie 贴到聊天、文档、提交或日志里。**

### 方式 A：本机已启动的调试 Chrome（推荐）

本机曾用独立配置目录启动过带远程调试端口的 Chrome：

```bash
open -na "Google Chrome" --args \
  --remote-debugging-port=9222 \
  --user-data-dir="$HOME/.triagedeck-gitee-chrome" \
  --no-first-run --no-default-browser-check \
  "https://gitee.com/altitude2021/TriageDeck/gitee_go"
```

在这个新窗口里登录 Gitee（账号 `altitude2021` / kuiwa 对应的 Gitee 账号）。
确认调试端口可用：

```bash
curl -sS http://127.0.0.1:9222/json/version | head -3
```

然后用 Python + `websocket-client` 调 CDP `Network.getAllCookies` 导出 `gitee.com` Cookie：

```bash
python3 -m pip install --user --quiet websocket-client
python3 - <<'PY'
import json, os, urllib.request, websocket
pages = json.load(urllib.request.urlopen('http://127.0.0.1:9222/json'))
ws_url = next(p['webSocketDebuggerUrl'] for p in pages if p.get('type') == 'page')
ws = websocket.create_connection(ws_url, timeout=15)
ws.send(json.dumps({'id': 1, 'method': 'Network.getAllCookies'}))
cookies = []
while True:
    msg = json.loads(ws.recv())
    if msg.get('id') == 1:
        cookies = msg.get('result', {}).get('cookies', [])
        break
header = '; '.join(
    f"{c['name']}={c['value']}"
    for c in cookies
    if 'gitee.com' in c.get('domain', '')
)
path = os.path.join(os.getcwd(), '.local', 'gitee-cookie.txt')
os.makedirs(os.path.dirname(path), exist_ok=True)
open(path, 'w').write(header)
os.chmod(path, 0o600)
print('saved cookies:', len(header), 'bytes')
PY
```

### 方式 B：手动从浏览器复制

在已登录 Gitee 的浏览器打开 F12 → Network → 选一个 `go-api.gitee.com` 请求 →
复制请求头 `Cookie` → 写入 `.local/gitee-cookie.txt`（一行）。

## 2. 内部 API（需 Cookie）

Base：`https://go-api.gitee.com/altitude2021/TriageDeck/gitee-go/ipipe/rest/v5`

| 用途 | 请求 |
|---|---|
| 流水线定义 | `GET /pipelines?ref=main` |
| 构建历史（最新在第 0 条） | `GET /pipelines/builds/history?ref=main&pageIndex=1&pageSize=5` |
| 单次构建详情（含 stages/jobs/record/loggers） | `GET /pipelines/builds/{buildId}` |
| 任务日志（logger URL 自带参数） | `GET <logger>`，返回 `data.logs` 字符串数组 |

请求要带 `Cookie: $(cat .local/gitee-cookie.txt)`、`Accept: application/json`。
返回 JSON 常见结构：`{"code":0,"data":...}`；`code=401/请先登录` 表示 Cookie 过期。
状态值：`RUNNING` / `SUCCESS` / `FAILED` / `CANCELED`；stage/job 初始为 `INIT`。
`record.loggers[]` 中每个 step 的 `status` 可能是 `SUCCESS` / `RUNNING` / `FAILED` / `WAITING`；
实现时必须给 message 判空，避免 `None[:160]` 报错。

## 3. 使用脚本（优先）

本 skill 自带脚本，直接用：

```bash
# 看最新一次构建状态 + 失败日志（默认取每段日志最后 200 行）
python3 .github/skills/gitee-pipeline-monitor/scripts/gitee_pipeline_status.py

# 连同成功步骤日志一起看
python3 .github/skills/gitee-pipeline-monitor/scripts/gitee_pipeline_status.py --logs-errors

# 指定构建 ID
python3 .github/skills/gitee-pipeline-monitor/scripts/gitee_pipeline_status.py --build-id 9588806
```

脚本输出：最新 `buildNumber/id/status`、提交 revision、各 stage/job 状态、失败步骤日志尾部。
监控建议：推送 `main` 后立即运行一次，之后每 20–60 秒轮询一次，直到 `status` 为
`SUCCESS`/`FAILED`/`CANCELED`；失败时读取失败步骤日志定位根因再修。

## 4. 常见故障与定位

- `services.gradle.org ... timeout (10000ms)`：Gitee Go 节点访问境外 Gradle 分发包超时。
  流水线已改为 curl 从 `mirrors.cloud.tencent.com` 预下载 + `unzip -q` 到
  `/root/.gradle/wrapper/dists/gradle-8.14.1-bin/...` 并写 `.ok`；注意 wrapper 必须在解压目录下找到已解压的 `gradle-8.14.1`。
- `docker.io/... dial tcp ... i/o timeout`：Gitee Go 节点访问 Docker Hub 超时。
  Dockerfile 已参数化 `BASE_REGISTRY`，流水线通过 `parameter: BASE_REGISTRY` 指向 TCR 镜像。
- `ccr.ccs.tencentyun.com/service/token ... 401 Unauthorized`：BuildKit 拉私有 TCR 基础镜像未带凭据。
  解决方向：把 TCR 基础镜像命名空间设为公开，或改用可匿名拉取的镜像源，或在流水线中显式登录/用其他构建步骤。
- `invalid reference format: repository name (${TCR_NAMESPACE}/triagedeck) must be lowercase`：
  `build@docker` YAML 中变量没有被替换，改用凭据模式（`type: cert` + `certificate: <凭据UID>`，见
  <https://gitee.com/profile/credentials>）或固定 `tag`。
- 推送私服报 `push access denied ... insufficient_scope`，且日志里 BuildKit 的 `[auth]` 拿到的 token
  没有 push 权限：`build@docker` 的 `type: account` 下 `${TCR_USERNAME}`/`${TCR_PASSWORD}` 未被替换，
  等同于匿名认证。改用「凭证管理」的 Docker Registry 凭据（`type: cert` + `certificate` 填凭据标识/UID）。
- 主机部署日志报 `set: Illegal option -o pipefail`：agent 用 `/bin/sh`（dash）执行脚本，
  `shell@agent` 的 `script` 不能使用 bash 专属语法（pipefail、`[[ ]]` 等）。
- 部署阶段失败且 job message 为 `agents not available`、没有日志：主机组 `triagedeck-deploy`
  没有在线 agent。在 Gitee Go 主机管理确认主机状态为「健康」，并在服务器检查
  `systemctl status gitee-go-runner` 与 `tail ~deploy/.agent/<AGENT_UUID>.log`；
  安装与 systemd 配置见 `docs/ops/git-hosting-failover.md` §3.1.1。
- Gitee Go 控制台 YAML 保存报 `stages[0].steps ...缺失`：`stages` 下每项直接写
  `name`/`displayName`/`steps`，不要再套一层 `stage:`。

## 5. 当无法登录/无 Cookie 时

退而用服务器侧事实判断是否部署成功（不能看到 Gitee 日志）：

```bash
ssh -i ~/.ssh/id_ed25519 deploy@1.15.146.245 \
  'docker ps --format "{{.Names}} {{.Image}} {{.Status}}"; grep ^TRIAGEDECK_IMAGE_TAG= /opt/triagedeck/.env'
curl -fsS https://app.kevivian.com/actuator/health
```

若需要继续排查构建失败，再请用户提供 Gitee Go 流水线失败日志或重新登录调试 Chrome 刷新 Cookie。
