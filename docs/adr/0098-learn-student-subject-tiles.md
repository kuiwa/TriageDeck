# ADR-0098 学习中心：卡片标签化与筛选/阶段汇总交互统一

- 状态：已实施
- 日期：2026-12-18
- 影响：`frontend/src/learn/LearnApp.tsx`、`frontend/src/learn/learn.css`、`learn` 档案年级接口
- 依据：任务 #180 后续交互优化

## 背景

学习中心各卡片（学生、学科筛选、历史作业、阶段汇总、档案信息、教材知识库）样式与交互不统一，
历史作业使用可折叠标题、错题标签占整行、打印存在空白页、顶栏误显示 Keycloak firstName `Test`。

## 决策

1. **统一网格标签**：卡片入口统一为 `.learn-subject-tiles` 网格（`repeat(auto-fill, minmax(220px, 1fr))`），
   标签带左侧 4px 颜色条；学科色板由 `subjectColor` 提供（语文金色 `#ca8a04` 避开错题红），学生色板由 `studentColor` 独立哈希取色。
2. **历史作业卡片**：
   - 删除「选择学生」卡片标题，合并学生与作业卡片（`.learn-history-panel`）；「新建作业」右侧为「生成阶段汇总」按钮；
   - 作业卡片中不再重复显示学生标签行；学生选择统一在顶部「档案信息」学生卡（`.learn-student-tile`）完成：
     点击学生卡只展开其「档案」卡片；点击某个年级/教材标签后选中并显示该教材关联的作业和阶段汇总；
   「编辑」按钮放在「添加年级 / 教材」后打开修改弹窗，档案删除按钮在弹窗内；
     学科标签行（点击筛选，再点取消）位于作业卡片内；
   - 每个学科标签后紧跟「XX汇总」标签，学科筛选与汇总筛选互斥单选；选中「XX汇总」时下方只显示对应学科阶段汇总卡片，
     点击卡片弹窗查看详情；删除顶部「阶段汇总」页签与 `StageReportPanel`；
   - 删除关键字过滤输入框；历史作业列表改为 `.learn-history-list` 网格卡片（左侧学科色条）。
3. **生成阶段汇总**：弹窗抽为 `StageReportDialog` 挂载在学生档案页；「生成阶段汇总」按钮仅在选中学科过滤标签时亮起可用，
   否则置灰（与「添加年级 / 教材」按钮禁用样式一致）。
4. **档案信息卡片**：
   - 删除「档案信息」标题，标题栏右侧依次为「添加档案」「添加年级 / 教材」；「添加年级 / 教材」未选中学生时置灰，选中后亮起；
   - 学生标签网格 + 展开后的年级/教材标签卡片（`.learn-grade-tags`）在同一卡片内（`.learn-grade-section`），
     每张标签显示学科色条、`学科 · 年级`、生效/未生效/教材失效状态、出版社/版本，以及「设为生效 / 设为失效」「修改」「删除」；
   - 移除管理年级折叠列表；新增 `DELETE /api/learn/children/{childId}/grades/{gradeId}/effective`（#30b）取消生效。
5. **教材知识库**：改为同款标签网格，首标签为「导入 / 更新教材」（管理员可见，点击切换导入表单），
   其后为教材标签（学科色条，点击看详情），不做过滤；导入标签字体与其他标签统一。
6. **错题标签与打印**：`.annotator-list` 改为自适应网格且左侧颜色条统一红色；
   题集打印根节点不再在 `afterprint` 卸载（避免选打印机时空白），常驻按需显示并由 `printSeq` 触发，多个视图通过 `triagedeck:print-start` 互斥（ADR-0097）。
7. **顶栏账号名**：优先显示 Keycloak `preferred_username`（原 `given_name` 为 `Test`）。

## 契约/代码改动清单

- 后端：`LearnProfileController`/`LearnProfileService`/`LearnChildRepository`（取消生效接口 `DELETE .../effective`）
- 前端：`LearnApp.tsx`、`learn.css`、`api.ts`；`docs/02b-contract.md`（#30b）、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`
- 文档：本 ADR、ADR-0097

## 测试计划

- `cd frontend && npm run build`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- 本地确认：学生/学科标签布局与颜色、筛选互斥与汇总卡片弹窗、生成汇总按钮亮起条件、年级标签生效/失效/删除、教材标签、顶栏用户名。

## 后果

- 正面：学习中心入口视觉统一紧凑；筛选与列表分离清晰；打印稳定。
- 负面：学生标签展开/收起状态不持久化（刷新后默认收起）。

## 提交记录

- commit-id：`655b50d`
- 后续追加提交：（本次）
- 提交信息：`T180(learn): 学习中心卡片标签化、筛选互斥与档案年级标签`
