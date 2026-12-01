#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

# docker compose 自己会读 .env；脚本里也要用 KEYCLOAK_HOST_PORT 做提示，先加载一次
if [[ -f .env ]]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
fi

if ! command -v docker >/dev/null 2>&1; then
  echo "ERROR: Docker CLI is required." >&2
  exit 1
fi

if ! docker info >/dev/null 2>&1; then
  echo "ERROR: Docker daemon is unavailable in this environment." >&2
  exit 1
fi

# ---------- Docker 运行时探测（用于给出正确的内存扩容提示） ----------
DOCKER_CONTEXT_NAME="$(docker context show 2>/dev/null || echo default)"

print_memory_hint() {
  echo "      扩容方式（按你的 Docker 运行时二选一）："
  if [[ "$DOCKER_CONTEXT_NAME" == colima* ]]; then
    echo "        Colima（macOS 本机，当前 context: ${DOCKER_CONTEXT_NAME}）:"
    echo "          colima stop && colima start --memory 4 --cpu 2"
    echo "          （宿主机共 8GB：建议 4GB，保守 3GB；改 ~/.colima/default/colima.yaml 后 colima restart 可持久化）"
    echo "        Docker Desktop（其他环境）:"
    echo "          Settings → Resources → Memory ≥6GB，Apply & Restart"
  else
    echo "        Docker Desktop（当前 context: ${DOCKER_CONTEXT_NAME}）:"
    echo "          Settings → Resources → Memory ≥6GB，Apply & Restart"
    echo "        Colima（macOS 本机）:"
    echo "          colima stop && colima start --memory 4 --cpu 2"
  fi
}

ALL_SERVICES=(postgres keycloak app)

echo "========================================"
echo "  TriageDeck 容器部署向导"
echo "========================================"
echo ""

# ---------- 第 1 步：选择要部署的 container ----------
echo "请选择要部署的 container 服务："
echo "  1) 全部 (postgres, keycloak, app) + 默认启用 Kafka profile"
echo "  2) 仅 postgres"
echo "  3) 仅 keycloak"
echo "  4) 仅 app"
echo "  5) 自定义组合 (多选)"
echo ""
read -rp "请输入选项 [1-5] (默认 1): " SVC_CHOICE
SVC_CHOICE="${SVC_CHOICE:-1}"

# 在 set -u 下先初始化，避免未定义变量报错
COMPOSE_PROFILE=""
APP_ALERT_INGRESS_MODE="kafka"
SPRING_KAFKA_LISTENER_AUTO_STARTUP="false"

# ---------- 第 1.5 步：选择告警入口模式（Kafka / Redis） ----------
# 只有会启动 app 的组合才需要问这个：1（全部）、4（仅 app）、5（自定义）。
# 2（仅 postgres）、3（仅 keycloak）不涉及 app 与队列，直接跳过，避免选了也无意义。
NEEDS_INGRESS_MODE=0
case "$SVC_CHOICE" in
  1|4) NEEDS_INGRESS_MODE=1 ;;
  5)   NEEDS_INGRESS_MODE=1 ;;   # 自定义可能包含 app，先问；未选 app 时会提示忽略
  *)   NEEDS_INGRESS_MODE=0 ;;
esac

if [[ "$NEEDS_INGRESS_MODE" -eq 0 ]]; then
  echo ""
  echo "本次不启动 app，跳过告警摄入入口模式选择（不启用 kafka / redis profile）。"
else
  echo ""
  echo "请选择告警摄入入口模式："
  echo "  1) Kafka（启用 --profile kafka，不启动 Redis）"
  echo "  2) Redis（启用 --profile redis，不启动 Kafka）"
  echo "  3) 不启动任何队列（app 只提供 HTTP 接口）"
  echo ""
  read -rp "请输入选项 [1-3] (默认 1): " MODE_CHOICE
  MODE_CHOICE="${MODE_CHOICE:-1}"

  case "$MODE_CHOICE" in
    1) COMPOSE_PROFILE="kafka" ;;
    2) COMPOSE_PROFILE="redis" ;;
    3) COMPOSE_PROFILE="" ;;
    *) echo "无效选项，默认使用 Kafka"; COMPOSE_PROFILE="kafka" ;;
  esac

  # 把入口模式真正传给 app 容器（compose 用 APP_ALERT_INGRESS_MODE 插值）。
  # 关键：非 Kafka 模式下必须同时关闭 Kafka 监听容器启动。
  # 原因：alert 的 AlertIngestListener 按 mode 条件装配，但 notify 的 NotificationListener 始终存在；
  # 未启动 Kafka 时它仍会去连 kafka:9092，主机名解析不到 → 启动阶段抛
  # "No resolvable bootstrap urls given in bootstrap.servers" 并让 app 退出(1)。
  if [[ "${COMPOSE_PROFILE}" == "redis" ]]; then
    export APP_ALERT_INGRESS_MODE="redis"
    export SPRING_KAFKA_LISTENER_AUTO_STARTUP="false"
  else
    # kafka 模式启用监听；选项 3（不启动任何队列）只提供 HTTP 接口，同样关闭监听
    export APP_ALERT_INGRESS_MODE="kafka"
    if [[ "${COMPOSE_PROFILE}" == "kafka" ]]; then
      export SPRING_KAFKA_LISTENER_AUTO_STARTUP="true"
    else
      export SPRING_KAFKA_LISTENER_AUTO_STARTUP="false"
    fi
  fi

  if [[ -n "${COMPOSE_PROFILE}" ]]; then
    echo "已选择入口模式: ${COMPOSE_PROFILE}（将启用 docker compose --profile ${COMPOSE_PROFILE}）"
  else
    echo "未启用任何队列 profile（app 仅提供 HTTP 接口，Kafka 监听已关闭）"
  fi
  if [[ "${COMPOSE_PROFILE}" == "redis" ]]; then
    echo "  注意: Redis 模式只接管 alert.ingested 入口；alert.cleared → notify 链路仍依赖 Kafka，本次不消费。"
  fi
fi

SERVICES=()
case "$SVC_CHOICE" in
  1)
    SERVICES=(postgres keycloak app)
    ;;
  2)
    SERVICES=(postgres)
    ;;
  3)
    SERVICES=(keycloak)
    ;;
  4)
    SERVICES=(app)
    ;;
  5)
    echo ""
    echo "可选基础服务："
    for i in "${!ALL_SERVICES[@]}"; do
      echo "  $((i+1))) ${ALL_SERVICES[$i]}"
    done
    echo ""
    read -rp "请输入服务编号，用空格分隔 (例如: 1 3): " -a SVC_IDXS
    SERVICES=()
    for idx in "${SVC_IDXS[@]}"; do
      case "$idx" in
        1) SERVICES+=(postgres) ;;
        2) SERVICES+=(keycloak) ;;
        3) SERVICES+=(app) ;;
        *) echo "  忽略无效编号: $idx" ;;
      esac
    done
    if [[ ${#SERVICES[@]} -eq 0 ]]; then
      echo "未选择任何服务，改为全部部署。"
      SERVICES=(postgres keycloak app)
    fi
    ;;
  *)
    echo "无效选项，改为全部部署。"
    SERVICES=(postgres keycloak app)
    ;;
esac

# 自定义组合里可能没选 app：此时入口模式无意义，丢弃 profile，避免白起 kafka/redis。
if [[ " ${SERVICES[*]} " != *" app "* ]] && [[ -n "${COMPOSE_PROFILE}" ]]; then
  echo ""
  echo "未选择 app，忽略入口模式 ${COMPOSE_PROFILE}（不启用对应 profile）。"
  COMPOSE_PROFILE=""
fi

# 根据入口模式自动加入对应的队列服务（--profile 仅激活，不自动启动容器）
if [[ "${COMPOSE_PROFILE}" == "kafka" ]]; then
  SERVICES+=(kafka)
elif [[ "${COMPOSE_PROFILE}" == "redis" ]]; then
  SERVICES+=(redis)
fi

echo ""
echo "已选择部署: ${SERVICES[*]}"

# ---------- 公网叠加文件检测 ----------
# 本脚本只用 docker-compose.yml。若当前 keycloak 是用 docker-compose.public.yml 起的
# （KC_HOSTNAME 为 https://...），直接重跑会把公网配置覆盖回 localhost，
# token 的 iss 与后端校验的 issuer 随即不匹配 → 公网登录立刻失效。
PUBLIC_OVERLAY="${REPO_ROOT}/docker-compose.public.yml"
KEEP_PUBLIC=0
CUR_KC_HOSTNAME="$(docker inspect triagedeck-keycloak-1 \
  --format '{{range .Config.Env}}{{println .}}{{end}}' 2>/dev/null \
  | sed -n 's/^KC_HOSTNAME=//p' | head -1)"
if [[ -f "${PUBLIC_OVERLAY}" && "${CUR_KC_HOSTNAME}" == https://* ]]; then
  echo ""
  echo "检测到 keycloak 当前运行在公网模式（KC_HOSTNAME=${CUR_KC_HOSTNAME}）。"
  echo "本脚本默认只用 docker-compose.yml，继续会把它覆盖回 localhost，公网登录随之失效。"
  read -rp "是否保留公网配置（叠加 docker-compose.public.yml）？[Y/n] (默认 Y): " KEEP_ANS
  KEEP_ANS="${KEEP_ANS:-Y}"
  if [[ ! "${KEEP_ANS}" =~ ^[Nn]$ ]]; then
    KEEP_PUBLIC=1
  fi
fi

# 后续所有 compose 调用统一走 $DC，公网模式下自动带上叠加文件
DC="docker compose"
if [[ "${KEEP_PUBLIC}" -eq 1 ]]; then
  DC="docker compose -f docker-compose.yml -f docker-compose.public.yml"
  echo "将使用: ${DC}"
fi

# ---------- 依赖补齐：缺依赖一定起不来 ----------
ORIGINAL_SERVICES=("${SERVICES[@]}")
RUNNING_SERVICES="$(${DC} ps --status running --services 2>/dev/null || true)"

# service -> 必备依赖（与 docker-compose.yml 的 depends_on 保持一致）
deps_of() {
  case "$1" in
    app)      echo "postgres keycloak" ;;
    keycloak) echo "postgres" ;;
    *)        echo "" ;;
  esac
}

ADDED_DEPS=()
changed=1
while [[ "$changed" -eq 1 ]]; do
  changed=0
  for svc in "${SERVICES[@]}"; do
    for dep in $(deps_of "$svc"); do
      if [[ " ${SERVICES[*]} " != *" $dep "* ]]; then
        SERVICES+=("$dep")
        ADDED_DEPS+=("$dep")
        changed=1
      fi
    done
  done
done
if [[ ${#ADDED_DEPS[@]} -gt 0 ]]; then
  echo ""
  echo "注意: 已自动补齐启动依赖: ${ADDED_DEPS[*]}"
fi

echo ""
echo "本次实际部署: ${SERVICES[*]}"
if [[ "${COMPOSE_PROFILE}" == "kafka" ]]; then
  echo "  （Kafka 模式：将启动 kafka 并自动执行 kafka-init 创建 topic）"
elif [[ "${COMPOSE_PROFILE}" == "redis" ]]; then
  echo "  （Redis 模式：将启动 redis，不依赖 Kafka）"
fi

# ---------- 资源预检：内存不足会让 kafka 被 OOMKill ----------
# 阈值 3.5GiB：4GB 的 VM 实际可见约 3.8GiB，不应每次都报；2GB/3GB 会正常告警
MIN_MEM_BYTES=3758096384
MEM_BYTES="$(docker info --format '{{.MemTotal}}' 2>/dev/null || echo 0)"
if [[ "$MEM_BYTES" =~ ^[0-9]+$ ]] && [[ "$MEM_BYTES" -lt "$MIN_MEM_BYTES" ]]; then
  echo ""
  echo "WARN: Docker 可用内存约 $((MEM_BYTES / 1024 / 1024))MB；postgres+kafka+keycloak+app 建议 ≥4GB（Docker Desktop ≥6GB）。"
  echo "      内存不足时 kafka 会被 OOMKill（ExitCode 137），app 随后报 'No resolvable bootstrap urls'。"
  print_memory_hint
fi

echo ""

# ---------- 第 2 步：是否停止已存在的 container ----------
read -rp "是否停止已存在的 container 后再启动？[Y/n] (默认 Y): " STOP_ANS
STOP_ANS="${STOP_ANS:-Y}"
STOP_EXISTING=1
if [[ "$STOP_ANS" =~ ^[Nn]$ ]]; then
  STOP_EXISTING=0
fi

# ---------- 第 3 步：是否 build 后端 ----------
read -rp "是否重新 build 后端 app 镜像？[y/N] (默认 N): " BUILD_ANS
BUILD_ANS="${BUILD_ANS:-N}"
DO_BUILD=0
if [[ "$BUILD_ANS" =~ ^[Yy]$ ]]; then
  DO_BUILD=1
fi

echo ""
echo "========================================"
echo "  部署配置确认"
echo "========================================"
echo "  服务: ${SERVICES[*]}"
# app 没部署时不展示入口模式，避免出现与本次无关的 kafka/redis 说法
if [[ " ${SERVICES[*]} " == *" app "* ]]; then
  echo "  入口模式: ${APP_ALERT_INGRESS_MODE}（Kafka 监听 auto-startup=${SPRING_KAFKA_LISTENER_AUTO_STARTUP}）"
else
  echo "  入口模式: 不适用（未部署 app）"
fi
echo "  停止已存在: $([[ "$STOP_EXISTING" -eq 1 ]] && echo "是" || echo "否")"
echo "  build 后端: $([[ "$DO_BUILD" -eq 1 ]] && echo "是" || echo "否")"
echo "========================================"
echo ""

# ---------- 执行 ----------
SERVICE_ARGS=()
for svc in "${SERVICES[@]}"; do
  SERVICE_ARGS+=("$svc")
done

# 只停用户显式选中的服务；自动补齐的依赖保持运行
STOP_ARGS=()
for svc in "${ORIGINAL_SERVICES[@]}"; do
  STOP_ARGS+=("$svc")
done

if [[ "$STOP_EXISTING" -eq 1 ]]; then
  echo "正在停止已存在的 container（仅显式选中的服务）: ${ORIGINAL_SERVICES[*]}"
  ${DC} stop "${STOP_ARGS[@]}" || true
fi

if [[ "$DO_BUILD" -eq 1 ]]; then
  echo "正在 build 后端 app 镜像..."
  ${DC} build app
fi

# Keycloak 用 postgres 独立库：先确保 postgres 就绪，再幂等建库（新机器/清库后自动兜底）
if [[ " ${SERVICES[*]} " == *" keycloak "* ]]; then
  echo "正在确保 postgres 就绪（keycloak 依赖它）..."
  ${DC} up -d --wait --wait-timeout 120 --no-deps postgres >/dev/null 2>&1 || true
  KC_DB_EXISTS="$(${DC} exec -T postgres psql -U triagedeck -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname='keycloak'" 2>/dev/null | tr -d '[:space:]')"
  if [[ "$KC_DB_EXISTS" != "1" ]]; then
    echo "正在创建 Keycloak 数据库 keycloak..."
    ${DC} exec -T postgres psql -U triagedeck -d postgres \
        -c "CREATE DATABASE keycloak OWNER triagedeck" >/dev/null 2>&1 \
      || echo "WARN: 创建 keycloak 库失败，可手工执行: docker compose exec postgres psql -U triagedeck -c \"CREATE DATABASE keycloak\""
  fi
fi

echo "正在启动 container: ${SERVICES[*]}"
set +e
# 依赖已在前面补齐，--no-deps 只用于避免 compose 连带处理未选中的服务
# --profile 仅在选择了 Kafka 或 Redis 入口模式时传入
if [[ -n "${COMPOSE_PROFILE}" ]]; then
  ${DC} --profile "${COMPOSE_PROFILE}" up -d --wait --wait-timeout 420 --no-deps "${SERVICE_ARGS[@]}"
else
  ${DC} up -d --wait --wait-timeout 420 --no-deps "${SERVICE_ARGS[@]}"
fi
UP_RC=$?
set -e

${DC} ps

# 仅在 Kafka 模式下才需要 kafka-init 创建 topic
if [[ "${COMPOSE_PROFILE}" == "kafka" && "$UP_RC" -eq 0 ]]; then
  echo ""
  echo "正在创建 Kafka topic（kafka-init）..."
  ${DC} --profile kafka up -d --no-deps kafka-init >/dev/null 2>&1 || true
  for _ in $(seq 1 36); do
    INIT_CID="$(${DC} ps -a -q kafka-init 2>/dev/null | head -1)"
    INIT_STATE="$(docker inspect -f '{{.State.Status}}' "$INIT_CID" 2>/dev/null || echo missing)"
    [[ "$INIT_STATE" == "exited" || "$INIT_STATE" == "missing" ]] && break
    sleep 5
  done
  INIT_STATE_FINAL="$(docker inspect -f '{{.State.Status}}' "$INIT_CID" 2>/dev/null || echo missing)"
  INIT_CODE="$(docker inspect -f '{{.State.ExitCode}}' "$INIT_CID" 2>/dev/null || echo 1)"
  if [[ "$INIT_STATE_FINAL" == "exited" && "$INIT_CODE" == "0" ]]; then
    echo "topic 创建完成。"
  elif [[ "$INIT_STATE_FINAL" == "running" ]]; then
    echo "WARN: kafka-init 仍在运行（工具 JVM 冷启动较慢）。创建是幂等的，稍后可用 ./scripts/create-kafka-topics.sh 复核。"
  else
    echo "WARN: kafka-init 未成功（state=$INIT_STATE_FINAL exit=$INIT_CODE）。可手动补建: ./scripts/create-kafka-topics.sh"
  fi
fi

if [[ "$UP_RC" -ne 0 ]]; then
  echo ""
  echo "========================================"
  echo "  启动失败诊断 (exit $UP_RC)"
  echo "========================================"
  for svc in "${SERVICE_ARGS[@]}"; do
    cid="$(${DC} ps -a -q "$svc" 2>/dev/null | head -1)"
    [[ -z "$cid" ]] && continue
    state="$(docker inspect -f '{{.State.Status}}' "$cid" 2>/dev/null || echo unknown)"
    code="$(docker inspect -f '{{.State.ExitCode}}' "$cid" 2>/dev/null || echo '-')"
    oom="$(docker inspect -f '{{.State.OOMKilled}}' "$cid" 2>/dev/null || echo false)"
    health="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}-{{end}}' "$cid" 2>/dev/null || echo -)"
    # 一次性任务正常结束（如 kafka-init）不算失败
    if [[ "$state" == "exited" && "$code" == "0" ]]; then
      continue
    fi
    if [[ "$state" != "running" || "$health" == "unhealthy" ]]; then
      echo ""
      echo "--- $svc: state=$state exit=$code oom=$oom health=$health"
      ${DC} logs --no-color --tail 20 "$svc" 2>/dev/null | sed 's/^/    /' || true
      if [[ "$oom" == "true" || "$code" == "137" ]]; then
        echo "    >>> 该容器被 OOMKill：Docker VM 内存不足，建议调到 ≥6GB 后重试。"
        print_memory_hint
      fi
    fi
  done
  echo ""
  echo "常见原因："
  echo "  1) Docker 内存不足 → kafka OOMKill(137) → app 报 'No resolvable bootstrap urls'。"
  echo "  2) keycloak 首次启动需 60~120s；超过 --wait-timeout(420s) 未 healthy 会判失败。"
  echo "  3) 端口占用：8080 / 8081 / 5432 / 19092（brew 的 kafka 用 9092，不冲突）。"
  if [[ "${COMPOSE_PROFILE}" != "kafka" ]]; then
    echo "  4) 当前为 ${APP_ALERT_INGRESS_MODE} 模式却仍报 Kafka 'No resolvable bootstrap urls'："
    echo "     说明 app 容器没拿到 APP_ALERT_INGRESS_MODE / SPRING_KAFKA_LISTENER_AUTO_STARTUP。"
    echo "     可在仓库根目录 export 后重跑本脚本，或用 docker compose config 检查插值结果。"
  fi

  # keycloak dev 模式用容器内 H2：异常终止（OOM/强杀/VM 停机）可能损坏 keycloakdb.mv.db
  if ${DC} logs --no-color --tail 300 keycloak 2>/dev/null \
       | grep -q "File corrupted while reading record"; then
    echo ""
    echo ">>> keycloak 的 H2 数据库文件损坏（dev 模式，数据在容器可写层，未挂卷）"
    echo "    docker compose rm -sf keycloak && docker compose up -d keycloak"
    echo "    realm 由 --import-realm 从 keycloak/realm-export.json 重新导入，不会丢配置。"
  fi
  exit "$UP_RC"
fi

echo
echo "TriageDeck is ready:"
echo "  App health: http://localhost:8080/actuator/health"
echo "  Keycloak:   http://localhost:${KEYCLOAK_HOST_PORT:-8081}/"
if [[ "${KEYCLOAK_HOST_PORT:-8081}" != "8081" ]]; then
  echo "  注意: Keycloak 对外端口是 ${KEYCLOAK_HOST_PORT}（宿主机 8081 被占用）。"
  echo "        frontend/.env 的 VITE_KEYCLOAK_URL 必须也是 http://localhost:${KEYCLOAK_HOST_PORT}"
fi
