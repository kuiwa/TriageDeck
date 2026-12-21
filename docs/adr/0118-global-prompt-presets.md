# ADR-0118 设置页提示词支持多条预设并选择生效项

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnSettingService`、`LearnSettingController`、`LearnSettingView`、`LearnSettingUpdateRequest`、`LearnPromptPresetView`、`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/api.ts`、契约 #73/#74、OpenAPI

## 背景

全局识别提示词原先只有一条（`recognize_prompt_extra`），调试不同识别规则时只能反复覆盖；
需要支持保存多条预设并选择其中一条生效，作业未设置专用提示词时使用生效项。

## 决策

1. 新增设置键 `recognize_prompt_presets`（JSON 数组 `{id,name,content}`，最多 20 条）与 `recognize_prompt_active_id`；
   生效预设内容继续同步写入 `recognize_prompt_extra`，识别逻辑（`LearnSettingService.recognizePromptExtra()`）
   与作业复制/专用提示词逻辑无需改动即可读取当前生效内容。
2. 兼容旧数据：没有预设但有 `recognize_prompt_extra` 时，读取时合成为一条 `id=legacy` 的「默认提示词」；
   旧 Put 单条 `recognizePromptExtra` 写入时清空预设键，下次读取自动合成。
3. 校验：预设 ≤20 条、名称 ≤50 字、内容 ≤1000 字；空内容预设忽略；缺失/重复 id 自动生成；
   生效 id 不存在时回退第一条；无预设时生效为空串。
4. 前端设置页提示词卡片改为预设标签网格：显示每条预设与「生效中」标记，可新增/删除/设为生效/编辑名称与内容，
   常见示例写入当前选中的预设；保存时提交全部预设与生效 id。

## 契约/代码改动清单

- 后端：`LearnPromptPresetView`（新）、`LearnSettingView`（新增 activeId/presets）、`LearnSettingUpdateRequest`（新增 presets/activeId + Preset）、`LearnSettingService`（预设读写/归一化/同步生效内容）、`LearnSettingController`
- 前端：`api.ts`（`PromptPreset`、`LearnSettings` 新字段、`updateSettings` 请求体）、`LearnApp.tsx`（`SettingsPanel` 预设管理）、`learn.css`（预设标签样式）
- 文档：`docs/02b-contract.md` #73/#74、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 测试：`LearnSettingServiceTest` 新增多预设保存并同步生效内容、生效 id 缺失回退第一条、超过 20 条拒绝 3 个用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnSettingServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：设置页新增两条提示词、切换生效项并保存后刷新仍保持；识别使用生效项内容；旧数据首次打开显示为「默认提示词」且生效。

## 后果

- 正面：可保存多套识别规则快速切换；兼容旧单条数据与旧请求字段。
- 负面：`learn_setting` 多两个键；生效项内容会复制写一份到 `recognize_prompt_extra`（冗余但便于兼容）。

## 修订（2026-12-21）：切换提示词未生效

- 现象/排查：线上 `learn_setting.recognize_prompt_active_id` 仍为 `legacy`，日志仅两次 `learn_prompt_presets_updated` 且 `activeId=legacy`；
  根因是前端「设为生效」只修改本地 state，必须再点「保存」才提交，容易漏点导致识别继续使用旧提示词。
- 修复：`SettingsPanel` 新增 `activatePreset`，「设为生效」点击即提交 `recognizePromptActiveId` 并持久化（保存中禁用按钮）；同步更新提示文案。

## 提交记录

- commit-id：ae2cbb8
- 提交信息：`feat(learn): 全局识别提示词支持多条预设与生效选择 [ai-generated]`
