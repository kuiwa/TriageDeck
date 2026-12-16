# ADR-0067 年级上下学期选择与每学科唯一生效年级

- 状态：已实施
- 日期：2026-12-16
- 影响：`:learn`（`LearnProfileService`、`LearnChildRepository`、`LearnTextbookRepository`）、`V16`、前端档案/任务创建、契约/OpenAPI
- 关联：ADR-0044、ADR-0050

## 背景

#111：每个孩子可以有多个学科，但需求希望每个学科只有一个生效年级，并新增年级上/下学期选择（如 七年级上 / 七年级下）。用户确认：直接把年级字符串写成带「上/下」，不新增数据库列。

## 决策

1. **年级值带学期**：`learn_child_grade.grade` 直接存 `七年级上` / `七年级下`；`V16` 不加列。
2. **按学科唯一生效**：`V16__learn_grade_effective_per_subject.sql` 删除原 `(child_id) WHERE effective` 部分唯一索引，新建 `uq_learn_child_grade_effective_subject (child_id, subject) WHERE effective`；`markEffective` 只清空同一孩子同一学科的其它生效行；新增年级时该学科无生效行则自动生效。
3. **教材兼容**：`LearnTextbookRepository#findIdByKey` 精确未命中时，年级带「上/下」回退基础年级（`七年级上` → `七年级`），基础年级也尝试 `上/下`；旧教材与带学期写法互相兼容。
4. **前端**：知识库/已有年级展开为「上/下」选项，排序按年级与学期；档案按学科卡片展示，提供 `七年级上/七年级下` 切换按钮与生效年级下拉，每个学科只显示一个生效；任务创建/编辑沿用孩子的带学期年级字符串。

## 契约/代码改动清单

- 迁移：`app/src/main/resources/db/migration/V16__learn_grade_effective_per_subject.sql`
- 后端：`LearnChildRepository`（`markEffective`、`findEffectiveGrade(childId, subject)`）、`LearnProfileService#addGrade`、`LearnTextbookRepository#findIdByKey`
- 前端：`LearnApp.tsx`（`ProfilePanel`、`TasksPanel`）、`learn.css`
- 契约/OpenAPI：§2.14、#26/#29/#30、`LearnGradeView`

## 测试计划

- `LearnSqlIT#should_keep_one_effective_grade_per_subject`、`should_find_textbook_by_base_grade_when_student_has_semester`。
- `./gradlew :learn:test --offline`；`npm run typecheck && npm run build`。

## 替代方案

- 新增 `semester` 列：用户明确无需新增列，不采用。
- 保持每孩子单一生效：无法满足多学科各自生效，不采用。

## 后果

- 正面：多学科可各自有生效年级；上/下选择直接体现在年级值；旧教材兼容。
- 负面：`V16` 需部署；同一学科相同年级重复添加受原唯一键约束。

## 提交记录

- commit-id：d3940e4（本批次统一提交）
- 提交信息：`T111(learn): 年级上下学期选择与按学科生效`
