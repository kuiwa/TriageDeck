# ADR-0019 天气前端管理与热更新门限

## 背景

天气告警后端已实现采集、规则评估、每日告警合并与系统清除（ADR-0016/0017/0018），但前端没有任何天气管理入口，用户无法通过 UI 查看或修改天气门限，也无法手动触发采集。生产环境下 `weather-alert-rules.json` 以只读挂载方式提供，修改后需重启应用才能生效，运维体验不佳。

## 决策

1. **前端新增“天气管理”标签页**，始终显示，不做角色判断显隐；接口调用权限由 Casbin `weather:configure` 控制，无权限时调用返回 403，前端展示错误提示。
2. **新增后端 API**：`GET /api/weather/rules` 查询当前门限；`PUT /api/weather/rules` 更新门限。
3. **热更新不失败**：`WeatherRuleService` 启动时若规则文件不存在/不可读，不抛异常，回退到内置默认配置；`PUT` 更新时优先写入文件，文件不可写（如 classpath 内资源）仅更新内存，立即生效，无需重启。
4. **门限配置表单**提供“重置为默认”按钮，将表单重置为合理默认值（temperatureC: LOW=30/MEDIUM=35/HIGH=38/CRITICAL=40；precipitationMm: LOW=5/MEDIUM=10/HIGH=20/CRITICAL=50）。
5. **手动采集按钮**复用已有 `POST /api/weather/collect`，对所有已注册城市执行一次 Open-Meteo 采集并发布 `weather.observation`。

## 契约/代码改动清单

### 后端（alert 模块）
- `alert/src/main/java/com/triagedeck/alert/weather/WeatherRuleService.java`：字段去 final，保存 `ResourceLoader`/`WeatherProperties` 引用；新增 `updateThresholds(JsonNode)` 支持写入文件并刷新内存，文件不可写时仅更新内存并返回提示；构造函数找不到文件时回退默认配置不抛异常。
- `alert/src/main/java/com/triagedeck/alert/api/WeatherConfigController.java`：新增 `GET /api/weather/rules`、`PUT /api/weather/rules`，均标注 `@RequirePermission(obj = "weather", act = "configure")`，不硬编码角色。
- `docs/api/openapi.yaml`：新增 `/api/weather/rules` GET/PUT 路径契约及 `WeatherRules` / `WeatherRulesUpdate` Schema。

### 前端（frontend/src）
- `frontend/src/shared/api/types.ts`：新增 `WeatherRulesView`、`WeatherRulesUpdateRequest` 类型。
- `frontend/src/shared/api/apiClient.ts`：新增 `fetchWeatherRules`、`updateWeatherRules`、`collectWeather` 三个 fetch 函数。
- `frontend/src/features/alerts/hooks/useWeatherRules.ts`：新建 Hook（查询+修改门限）。
- `frontend/src/features/alerts/hooks/useWeatherCollect.ts`：新建 Hook（手动触发采集）。
- `frontend/src/features/alerts/components/WeatherRulesPanel.tsx`：新建，温度/降水门限表单 + 保存 + 重置默认。
- `frontend/src/features/alerts/components/WeatherCollectPanel.tsx`：新建，城市列表 + 手动采集按钮 + 结果反馈。
- `frontend/src/App.tsx`：新增 `"weather"` 标签页入口，与现有标签页并列，始终显示。
- `frontend/src/shared/api/schema.d.ts`：由 openapi-typescript 重新生成（或手动同步新增路径与 Schema）。

### 文档
- `docs/adr/0019-weather-frontend-management.md`：本文件。

## 测试计划

- `./gradlew :alert:test` 后端测试通过，含新增 `WeatherConfigControllerTest` 的 GET/PUT /api/weather/rules 用例。
- `cd frontend && npm run build` 前端构建通过，无 TypeScript 错误。
- `PUT /api/weather/rules` 修改门限后，无需重启，后端立即按新门限评估（可通过 `GET /api/weather/rules` 验证返回值已变）。
- 前端“天气管理”标签页可见，表单可编辑并保存，手动采集按钮可点击。

## 替代方案

- **前端权限显隐**：考虑过根据 `whoami.permissions` 中 `weather:configure` 决定标签页是否显示，但用户要求始终显示，故采用“始终显示，接口 403 时提示”。
- **热更新失败回退**：考虑过文件不可写时返回 500，但用户要求不失败，故改为仅更新内存并返回提示。

## 后果

- 正面：运维可通过前端直接修改天气门限并立即生效，无需重启应用；前端有完整的天气管理入口。
- 负面：classpath 内资源不可写，热更新仅作用于内存，重启后恢复；生产环境需确保 `weather-alert-rules.json` 挂载为 `file:` 路径以持久化修改。
- 提交记录：`df7ecc2` T19(alert+frontend): 天气前端管理与热更新门限
