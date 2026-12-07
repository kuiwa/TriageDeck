# ADR-0020 配置默认值在仓库、覆盖在服务器

- 状态：接受，已实施
- 日期：2026-12-07
- 影响：`alert` 天气规则加载、`docker-compose.yml` 挂载方式、`scripts/deploy-server.sh`、`.gitignore`
- 依赖：ADR-0018（规则文件与显式失败）、ADR-0019（热更新）

## 背景

ADR-0018 规定规则文件缺失时显式失败，ADR-0019 又让应用在文件缺失时回退内置默认值，两者对"缺失"的容忍度不一致。实际部署中暴露出三个问题：

1. `docker-compose.yml` 把宿主机仓库路径 `alert/src/main/resources/weather-alert-rules.json` 作为 bind 源。服务器工作树不跟随 `main`，该文件不存在时 Docker 会**静默创建一个同名空目录**，容器读到空内容后抛 `IllegalStateException: 天气规则 JSON 顶层必须是对象`，app 启动 6 秒即退出，CD 连续 4 次判定 unhealthy 并回滚。
2. 修复过程中一度让 CD 把仓库里的规则文件 scp 到部署目录。这与"服务器独有配置不应放进仓库目录"矛盾：同一个文件既被当作仓库默认值，又被当作服务器配置流转。
3. 只有目录挂载才安全：单文件 bind 源缺失会产生空目录，而目录 bind 源缺失只会被创建为空目录，应用可自行补齐文件。

## 决策

### 1. 仓库只提供默认配置，并保证镜像可独立工作

- `alert/src/main/resources/weather-alert-rules.json` 是**镜像内默认配置**（classpath），随 jar 发布。
- 默认值必须能让应用在完全没有外部配置时正常启动并工作。
- 默认 JSON 不被 Git 忽略；它属于代码资产，不是环境配置。

### 2. 服务器配置放在专门的目录

- 容器挂载整个目录：`${WEATHER_RULES_HOST_DIR:-./.local/weather}:/etc/triagedeck/weather`。
- 应用读取 `file:/etc/triagedeck/weather/weather-alert-rules.json`。
- 服务器上目录固定为 `/opt/triagedeck/weather/`，由 `deploy-server.sh` 创建并写入 `.env` 的 `WEATHER_RULES_HOST_DIR`。
- CD **不下发**规则文件：只传 `docker-compose.yml`、`compose.server.yml`、`deploy-server.sh`。
- 仓库`.gitignore` 忽略根级 `/weather/`，避免部署目录恰好是 git 工作树时污染 `git status`。

### 3. 缺失即用默认生成，存在即沿用

`WeatherRuleService` 启动时按以下顺序处理：

| 情况 | 行为 |
|---|---|
| 配置路径的文件存在且顶层是对象 | 使用文件内容 |
| 配置路径的文件不存在 / 长度 0 / 是目录 / 不可读 | 读取仓库内 `classpath:weather-alert-rules.json` 作为模板，尽力写回配置路径后使用 |
| 连 classpath 默认配置也不可用 | 使用全 `INFO` 的内置兜底，仅告警不启动失败 |
| 文件存在但内容非法（顶层非对象、未知指标、级别非法、门限不单调） | 抛 `IllegalStateException`，启动失败 |

默认值只有一处来源：仓库里的 `alert/src/main/resources/weather-alert-rules.json`。代码里不再重复写一份数字常量，避免两处漂移。生成逻辑为"文件不存在才创建"，绝不覆盖已有的自定义配置。

### 4. 部署脚本前置校验

- 创建 `/opt/triagedeck/weather/`。
- 迁移旧布局：若 `.env` 的 `WEATHER_RULES_HOST_FILE` 或部署目录根部的 `weather-alert-rules.json` 存在，搬进 `weather/`，再把旧变量注释掉。
- 挂载目录存在但不是目录、或规则文件存在但不是普通文件时，直接报错退出。

## 契约/代码改动清单

- `alert/.../WeatherRuleService.java`：抽 `loadOrCreateRules()`；默认值改为读取 `classpath:weather-alert-rules.json`（不再在代码里重复数字常量）；用 `AbstractFileResolvingResource` 判断"普通文件且非空"，`WritableResource` 写回；修正 ADR-0019 遗留的 `instanceof java.io.File` 永不成立问题（`FileSystemResource` 不继承 `java.io.File`，热更新此前从未真正落盘）。
- `docker-compose.yml`：改为目录挂载；`WEATHER_RULES_FILE` 指向 `/etc/triagedeck/weather/...`。
- `scripts/deploy-server.sh`：创建目录、迁移旧布局、校验路径类型、维护 `.env`。
- `.github/workflows/cd.yml`：移除规则文件下发。
- `.gitignore`：`/weather-alert-rules.json` → `/weather/`。
- `.env.example`：`WEATHER_RULES_HOST_FILE` → `WEATHER_RULES_HOST_DIR`。
- `AGENTS.md` §10：把本原则写成硬约束。
- `docs/02b-contract.md`、`docs/ops/cd-deployment.md`：同步说明。

## 测试计划

- `WeatherRuleServiceTest`：规则文件缺失时生成默认文件并返回默认门限；路径是目录时回退默认；顶层非对象仍显式失败；`updateThresholds` 真正写回文件。
- `./gradlew :alert:test`。
- `docker compose -f docker-compose.yml -f compose.server.yml config --quiet`。
- 服务器实测：删除 `/opt/triagedeck/weather/weather-alert-rules.json` 后启动，应用生成默认文件且 healthy。

## 替代方案

- **继续挂单个文件并加 `create_host_path: false`**：能让失败提前，但仍是"缺文件就起不来"，违反本原则，拒绝。
- **让 CD 下发规则文件**：把环境配置塞进仓库流转，与"服务器独有配置不进仓库"冲突，拒绝。
- **把规则文件写进环境变量**：多级门限 JSON 不适合环境变量，且破坏热更新与可读性，拒绝。
- **缺失时仅回退内存默认值、不落盘**：每次重启都空跑默认值，运维无法在服务器上看到与调整实际生效配置，拒绝。

## 后果

### 正面

- 镜像在没有任何外部配置时也能启动，CD 不再因缺配置失败。
- 仓库与服务器配置职责清晰：默认值进仓库，环境值进 `/opt/triagedeck/weather/`。
- 热更新（`PUT /api/weather/rules`）在文件可写时真正持久化。

### 代价与限制

- 应用首次启动会在挂载目录写文件，容器以 root 运行时该文件为 `root:root`；手工编辑需 sudo，常规调整走 UI。
- 目录挂载意味着该目录内其他文件也会对容器可见，运维不要把敏感文件放进去。
- 只读挂载（`:ro`）时热更新仅作用于内存，重启失效。

## 提交记录

- 待填：本次修复的 commit id
