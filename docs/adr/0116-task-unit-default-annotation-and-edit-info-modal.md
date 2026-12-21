# ADR-0116 作业关联单元后标记默认关联该单元；编辑信息改为弹窗

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnTaskService`、`LearnAnalysisService`、`LearnTextbookRepository`、`frontend/src/learn/LearnApp.tsx`、契约 #43/#44/#64

## 背景

1. 作业详情「编辑信息」点击后在抽屉内展开内联编辑区，空间局促且与详情内容混排，需要改为弹窗编辑。
2. 作业关联了单元（`unitNo`）时，AI 识别与手工添加的标记只有在检索精确命中教材章节时才挂章节，未命中的
   `chapterId` 为空（「不关联」）。用户希望此时所有标记默认关联该单元。

## 决策

1. `LearnTaskService.scopeFor` 在计算单元前缀后，按前缀查找教材根级章节 id（`LearnTextbookRepository.findRootChapterIdByPrefix`），
   写入 `TaskScope.unitChapterId`。
2. 标记章节默认值：
   - AI 识别（`LearnAnalysisService.replaceModelAnnotations`）：WRONG 先按 `locate` 精确检索，未命中或非 WRONG 时回退到 `unitChapterId`（知识点为空）；
   - 手工新增/修改标注：无显式 `chapterId` 时 WRONG 先检索，未命中或其它状态回退 `unitChapterId`（`withUnitFallback`）；
   - `reassociateAnnotations`（修改任务信息/重新关联按钮）对所有未挂章节的标注执行同样逻辑，不再只处理 WRONG。
3. 前端 `TasksPanel` 的「编辑信息」内联区移除，改为复用 `Modal` 弹窗（复用原有年级/单元/自定义单元/做题日期字段与保存逻辑）。

## 契约/代码改动清单

- 后端：`LearnTextbookRepository.findRootChapterIdByPrefix`、`LearnTaskService.TaskScope/scopeFor/withUnitFallback/addAnnotation/updateAnnotation/reassociateAnnotations`、`LearnAnalysisService.analyze/analyzeSingleImage/replaceModelAnnotations` 传递 `unitChapterId`
- 前端：`LearnApp.tsx`（编辑信息改弹窗）
- 文档：`docs/02b-contract.md` #43/#44/#64
- 测试：`LearnTaskServiceTest` 新增单元根章节解析、单元回退与显式章节保留用例

## 测试计划

- `./gradlew :learn:test --tests '*LearnTaskServiceTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- `cd frontend && npm run build`
- 手动验证：点击「编辑信息」弹出弹窗并保存成功；作业选择单元后识别/手工添加的标记在编辑框中「对应章节」默认显示该单元（精确命中时显示具体章节）；「重新关联教材」可补齐未挂章节标记。

## 后果

- 正面：所有标记至少有单元级关联；编辑信息操作更清晰。
- 负面：标记章节下拉会多出单元根章节这一层级（无法表达「不关联」，需显式选具体章节才会改）。

## 提交记录

- commit-id：（待回填）
- 提交信息：`feat(learn): 作业关联单元后标记默认关联该单元，编辑信息改弹窗 [ai-generated]`
