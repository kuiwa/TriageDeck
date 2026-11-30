#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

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

ALL_SERVICES=(postgres kafka keycloak app)

echo "========================================"
echo "  TriageDeck 容器部署向导"
echo "========================================"
echo ""

# ---------- 第 1 步：选择要部署的 container ----------
echo "请选择要部署的 container 服务："
echo "  1) 全部 (postgres, kafka, keycloak, app)"
echo "  2) 仅 postgres"
echo "  3) 仅 kafka"
echo "  4) 仅 keycloak"
echo "  5) 仅 app"
echo "  6) 自定义组合 (多选)"
echo ""
read -rp "请输入选项 [1-6] (默认 1): " SVC_CHOICE
SVC_CHOICE="${SVC_CHOICE:-1}"

SERVICES=()
case "$SVC_CHOICE" in
  1)
    SERVICES=(postgres kafka keycloak app)
    ;;
  2)
    SERVICES=(postgres)
    ;;
  3)
    SERVICES=(kafka)
    ;;
  4)
    SERVICES=(keycloak)
    ;;
  5)
    SERVICES=(app)
    ;;
  6)
    echo ""
    echo "可选服务："
    for i in "${!ALL_SERVICES[@]}"; do
      echo "  $((i+1))) ${ALL_SERVICES[$i]}"
    done
    echo ""
    read -rp "请输入服务编号，用空格分隔 (例如: 1 4): " -a SVC_IDXS
    SERVICES=()
    for idx in "${SVC_IDXS[@]}"; do
      case "$idx" in
        1) SERVICES+=(postgres) ;;
        2) SERVICES+=(kafka) ;;
        3) SERVICES+=(keycloak) ;;
        4) SERVICES+=(app) ;;
        *) echo "  忽略无效编号: $idx" ;;
      esac
    done
    if [[ ${#SERVICES[@]} -eq 0 ]]; then
      echo "未选择任何服务，改为全部部署。"
      SERVICES=(postgres kafka keycloak app)
    fi
    ;;
  *)
    echo "无效选项，改为全部部署。"
    SERVICES=(postgres kafka keycloak app)
    ;;
esac

echo ""
echo "已选择部署: ${SERVICES[*]}"

# ---------- 依赖补齐：缺依赖一定起不来 ----------
ORIGINAL_SERVICES=("${SERVICES[@]}")
RUNNING_SERVICES="$(docker compose ps --status running --services 2>/dev/null || true)"

# service -> 必备依赖（与 docker-compose.yml 的 depends_on 保持一致）
deps_of() {
  case "$1" in
    app)      echo "postgres kafka keycloak" ;;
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

# kafka 没有持久卷：本次若（重）启动 kafka，4 个 topic 会丢，需要 kafka-init 重建
NEED_KAFKA_INIT=0
if [[ " ${SERVICES[*]} " == *" kafka "* ]] && ! grep -qx "kafka" <<<"$RUNNING_SERVICES"; then
  NEED_KAFKA_INIT=1
fi

echo ""
echo "本次实际部署: ${SERVICES[*]}"
if [[ "$NEED_KAFKA_INIT" -eq 1 ]]; then
  echo "  （kafka 将被启动/重建，随后自动执行 kafka-init 创建 topic）"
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
  docker compose stop "${STOP_ARGS[@]}" || true
fi

if [[ "$DO_BUILD" -eq 1 ]]; then
  echo "正在 build 后端 app 镜像..."
  docker compose build app
fi

# Keycloak 用 postgres 独立库：先确保 postgres 就绪，再幂等建库（新机器/清库后自动兜底）
if [[ " ${SERVICES[*]} " == *" keycloak "* ]]; then
  echo "正在确保 postgres 就绪（keycloak 依赖它）..."
  docker compose up -d --wait --wait-timeout 120 --no-deps postgres >/dev/null 2>&1 || true
  KC_DB_EXISTS="$(docker compose exec -T postgres psql -U triagedeck -d postgres -tAc \
      "SELECT 1 FROM pg_database WHERE datname='keycloak'" 2>/dev/null | tr -d '[:space:]')"
  if [[ "$KC_DB_EXISTS" != "1" ]]; then
    echo "正在创建 Keycloak 数据库 keycloak..."
    docker compose exec -T postgres psql -U triagedeck -d postgres \
        -c "CREATE DATABASE keycloak OWNER triagedeck" >/dev/null 2>&1 \
      || echo "WARN: 创建 keycloak 库失败，可手工执行: docker compose exec postgres psql -U triagedeck -c \"CREATE DATABASE keycloak\""
  fi
fi

echo "正在启动 container: ${SERVICES[*]}"
set +e
# 依赖已在前面补齐，--no-deps 只用于避免 compose 连带处理未选中的服务
docker compose up -d --wait --wait-timeout 420 --no-deps "${SERVICE_ARGS[@]}"
UP_RC=$?
set -e

docker compose ps

# kafka 是新建的 → 补建 topic（一次性任务，不参与 --wait）
if [[ "$UP_RC" -eq 0 && "$NEED_KAFKA_INIT" -eq 1 ]]; then
  echo ""
  echo "正在创建 Kafka topic（kafka-init）..."
  docker compose up -d --no-deps kafka-init >/dev/null 2>&1 || true
  for _ in $(seq 1 36); do
    INIT_CID="$(docker compose ps -a -q kafka-init 2>/dev/null | head -1)"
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
    cid="$(docker compose ps -a -q "$svc" 2>/dev/null | head -1)"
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
      docker compose logs --no-color --tail 20 "$svc" 2>/dev/null | sed 's/^/    /' || true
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

  # keycloak dev 模式用容器内 H2：异常终止（OOM/强杀/VM 停机）可能损坏 keycloakdb.mv.db
  if docker compose logs --no-color --tail 300 keycloak 2>/dev/null \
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
echo "  Keycloak:   http://localhost:8081/"
