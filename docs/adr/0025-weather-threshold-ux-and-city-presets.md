# ADR-0025 天气门限即时校验、INFO 只读与常见城市预设

- 状态：接受，已实施
- 日期：2026-12-08
- 影响：`frontend` 天气门限编辑/展示、采集城市面板、`src/shared/weatherThresholds.ts`、`src/shared/weatherCities.ts`
- 依赖：ADR-0017（动态配置）、ADR-0021（双区间门限与城市注册表）

## 背景

ADR-0021 落地了高温/低温双区间与城市覆盖，但前端编辑体验仍有三个问题：

1. **单调性误报（缺陷）**：`weatherThresholds.ts` 的 `isHighMonotonic` / `isLowMonotonic`
   按 `SEVERITY_ORDER = [CRITICAL, HIGH, MEDIUM, LOW, INFO]` 遍历，而语义与后端
   `WeatherRuleService.ORDERED = [LOW, MEDIUM, HIGH, CRITICAL]` 相反。默认高温 30/35/38/40
   在 CRITICAL→HIGH 比较时被判为「下降」，导致默认配置也保存失败，报
   「高温门限必须随级别升高而递增」。
2. **校验时机太晚**：错误只在点击保存后出现，且不指出是高温、低温还是降水，用户难以定位。
3. **INFO 被当成可配置等级**：编辑表单渲染 INFO 行（空滑块），用户拖动后会把 `INFO`
   写进请求体；后端 `CONFIGURABLE_SEVERITIES` 只接受四级，会以「天气规则门限无效」拒绝。
4. **新增城市需要手输经纬度**：常见城市坐标固定，手输既慢又容易出错。

## 决策

### 1. 单调性按后端顺序校验

在 `weatherThresholds.ts` 暴露 `CONFIGURABLE_SEVERITIES = ["LOW","MEDIUM","HIGH","CRITICAL"]`，
两个单调性函数改为按该顺序升序遍历；`INFO` 不参与门限比较。与后端保持同一判据：

- 高温：级别升高门限不减；
- 低温：级别升高门限不增。

### 2. 编辑时即时校验，保存时覆盖全部范围

- 编辑表单从当前编辑对象派生高温/低温/降水三个 section 的校验结果，**每次改值立即**在对应
  section 下方显示 `error-inline`。
- 保存时仍对 `defaults + 所有城市覆盖` 做全量校验；若错误位于其他城市覆盖，自动把
  「配置对象」切换到该城市，让错误直接可见。
- 保存按钮保持可用，由校验守卫拦截非法数据，避免用户找不到被禁用的原因。

### 3. INFO 保留展示但只读

- 编辑表单只渲染 4 个可配置等级的行；INFO 行显示级别徽标与
  「自动：未命中任何门限时为 INFO」，无滑块与输入框。
- 只读视图的 INFO 行三列合并显示同一说明，不再显示三个「—」。
- 请求体永远不会包含 INFO，避免后端拒绝。

### 4. 常见城市固定数据放一个文件

- 新增 `frontend/src/shared/weatherCities.ts`，导出 `WEATHER_CITY_PRESETS`：
  `id`（小写拼音/英文 slug）、`labelZh`、`labelEn`、`latitude`、`longitude`。
- 覆盖约 40 个常见城市（国内主要城市、港澳台、东京/首尔/新加坡/伦敦/巴黎/纽约/
  旧金山/悉尼/莫斯科/迪拜）。
- 城市面板新增「常用城市」下拉；选择后自动填充城市名与经纬度，仍可手动修改。
- 键使用 slug（如 `shanghai`）而不是中文名：注册表、告警消息、URL 中保持稳定，
  显示名按当前语言取 `labelZh` / `labelEn`。

## 契约/代码改动清单

- `frontend/src/shared/weatherThresholds.ts`：新增 `CONFIGURABLE_SEVERITIES`，修正两个单调性函数。
- `frontend/src/shared/weatherCities.ts`（新增）：固定城市预设与 `findCityPreset`。
- `frontend/src/features/alerts/components/WeatherRulesEditForm.tsx`：即时校验、INFO 只读、保存跳转。
- `frontend/src/features/alerts/components/WeatherRulesView.tsx`：INFO 行自动推导说明。
- `frontend/src/features/alerts/components/WeatherLocationsPanel.tsx`：常用城市下拉与坐标回填。
- `frontend/src/shared/i18n/messages/{zh,en}/weather.ts`：新增提示文案。
- 后端、OpenAPI、DDL 均无改动；注册接口已支持 `latitude` / `longitude`。

## 测试计划

1. `cd frontend && npm run build`（`tsc -b` + `vite build`）必须通过。
2. 默认规则 30/35/38/40 与低温 10/5/0/-5 不再触发校验错误。
3. 将 HIGH 高温调到低于 MEDIUM 时，高温 section 立即出现错误；改回后错误消失。
4. 将某城市覆盖改成非法值并保存，界面自动切到该城市并显示错误。
5. INFO 行只读，保存请求体只含 LOW/MEDIUM/HIGH/CRITICAL。
6. 选择「上海」后城市名、纬度、经度自动填充，可继续手动修改。

## 替代方案

- **隐藏 INFO 行**：更简洁，但用户会疑惑「为什么只有四级」；保留只读行更能解释 INFO 的来源。
- **中文城市名作为键**：显示直观，但会进入注册表、告警消息与 URL，跨语言与编码成本更高。
- **城市预设放后端**：可作为后续统一数据源；当前前端只用于表单回填，固定文件足够且不增加接口。

## 后果

- 正面：默认配置可正常保存；错误定位从「保存后一句总提示」变成「改值即提示」；新增城市几秒完成。
- 负面：城市预设有两处数据来源（前端预设与 `app.weather.coordinates`），新增城市仍需更新前端文件。
- 回滚：仅前端静态资源，还原对应提交即可；不影响已注册城市与后端门限。

## 提交记录

- `c2687fb` fix(weather): 修复门限单调性误报并新增城市预设 (13/14/18) [ai-generated]
