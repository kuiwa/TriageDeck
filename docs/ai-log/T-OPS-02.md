# T-OPS-02 执行记录（Docker 运行时感知的内存提示：Colima）

- 本任务给模型读了什么：`scripts/start-stack.sh`（预检与失败诊断段）、`README.md` §5.1、现场环境（`docker context show`、`docker info`、`colima status` / `colima list`、`~/.colima/default/colima.yaml`）。
- 一次通过还是返工几次：一次通过；中间有一个小返工——`echo "... $DOCKER_CONTEXT_NAME）"` 里变量后紧跟全角括号，bash 把 `）` 当变量名的一部分（`set -u` 报 unbound），改成 `${DOCKER_CONTEXT_NAME}` 后正常。
- 人工改了哪里：无。

## 现场事实

```text
docker context show  → colima
colima list          → default  Running  x86_64  4  2GiB  100GiB  docker
~/​.colima/default/colima.yaml → cpu: 4, memory: 2, vmType: vz, arch: x86_64
```

即：Docker 跑在 Colima VM 里，VM 只有 **2 GiB**；原脚本提示的 “Docker Desktop → Settings → Resources” 对本机无效。

## 改动

| 文件 | 变化 |
|---|---|
| `scripts/start-stack.sh` | 新增 `DOCKER_CONTEXT_NAME="$(docker context show)"` + `print_memory_hint()`：context 以 `colima` 开头时给 `colima stop && colima start --memory 8 --cpu 4`，否则给 Docker Desktop 路径；预检 `WARN` 与 OOM 诊断两处都改为调用它 |
| `README.md` §5.1 | 说明“Docker VM 内存 ≥6GB”、按运行时给扩容命令、OOMKill→app 报错因果、以及 Colima `ARCH=x86_64` 模拟导致容器内编译极慢的提示 |

## 验收

```text
bash -n scripts/start-stack.sh                         → syntax_exit=0
printf '2\nN\nN\n' | bash scripts/start-stack.sh       → run_exit=0
  输出: WARN: Docker 可用内存约 1965MB；…建议 ≥4GB（Docker Desktop ≥6GB）。
        Colima（macOS 本机，当前 context: colima）:
          colima stop && colima start --memory 4 --cpu 2
          （宿主机共 8GB：建议 4GB，保守 3GB；改 ~/.colima/default/colima.yaml 后 colima restart 可持久化）
        Docker Desktop（其他环境）:
          Settings → Resources → Memory ≥6GB，Apply & Restart
  → "TriageDeck is ready"（仅 postgres，栈保持健康）
```

## 修正（用户反馈）

- 脚本是多环境共用的：**Colima 与 Docker Desktop 两条提示都要保留**（不是二选一）。
- 本机（macOS）只有 8GB 内存，Colima 不能配 8GB；CPU 也只能给 2 →
  Colima 侧改为 `--memory 4 --cpu 2`，并注明"宿主机共 8GB：建议 4GB，保守 3GB"；Docker Desktop 仍是 ≥6GB。
- `README.md` 同步改成双运行时说明（Colima 4GB/2CPU；Docker Desktop ≥6GB）。

