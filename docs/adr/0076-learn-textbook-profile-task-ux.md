# ADR-0076 教材知识库、档案信息与作业详情交互调整

- 状态：已实施
- 日期：2026-12-17
- 影响：`LearnTextbookService`/`Repository`/`LearnChapterView`、`LearnApp`、`AnnotationCanvas`、`learn.css`、`api.ts`、契约/OpenAPI/schema

## 背景

任务 #147–#149：
- 教材知识库：示例教材需允许删除；前端不展示教材/章节/知识点 ID；导入时用下拉选择年级（一年级上～九年级下）、学科（语文/数学/英语）、出版社（常见出版社+自定义）、版本并自动生成标题；删除校对参考选项；章节正文完整展示。
- 档案信息：删除「学生档案」卡片，保留的卡片标题改为「档案信息」；学科卡片只显示已添加的学年学期。
- 作业与错题：合并图片上方与顶部「更多操作」，识别统计移入顶部「更多操作」；错题标记标签移到图片上方；修复编辑框长按拖拽；压缩题集空白；「新建作业任务」卡片改为「新建作业」按钮 + 弹窗，按钮放入「选择学生」卡片。

## 决策

1. **章节完整正文**：`LearnChapterView` 增加 `content` 字段，详情查询按切片 ordinal 拼回完整正文并去掉入库时的「章节：<path>」前缀；保留 `preview` 兼容旧调用。
2. **内置示例可删**：移除 `LearnTextbookService#delete` 的 BUILTIN 限制，前端始终显示「删除教材」；保留「BUILTIN 不可被导入覆盖」的幂等保护。
3. **教材导入表单**：导入区增加年级/学科/出版社（含自定义）/版本字段，标题按 `年级+学科（出版社·版本）` 自动生成；提交时用表单元数据覆盖草稿 `textbook` 元数据；移除校对参考上传、预览与下载。
4. **前端隐藏数据库 ID**：教材详情不再渲染教材/章节/知识点 ID。
5. **档案页**：移除「学生档案」卡片；「档案」改为「档案信息」；学科卡片的学期切换仅渲染已添加的年级。
6. **作业详情**：`AnnotationCanvas` 的更多操作（识别本页/隐藏图片/隐藏标记/缩放）通过 portal 挂载到顶部「更多操作」卡片；识别统计一并移入；错题标记标签列表上移到图片上方；错题集保持在全题集上方。
7. **编辑框拖拽**：改为 pointerdown 后启动 350ms 长按时序，使用 window 级 pointermove/pointerup 监听并禁止 contextmenu/touch-action 干扰；支持在编辑框任意非按钮区域长按拖动。
8. **题集空白**：屏幕隐藏 `.wrong-book-space` 占位，打印时保留 110px 答题空白。
9. **新建作业**：移除独立卡片；「选择学生」卡片右上角新增「新建作业」按钮，点击弹出共享 Modal 表单。

## 契约/代码改动清单

- `learn/src/main/java/com/triagedeck/learn/api/LearnChapterView.java`、`repo/LearnTextbookRepository.java`、`service/LearnTextbookService.java`。
- `frontend/src/learn/LearnApp.tsx`、`components/AnnotationCanvas.tsx`、`learn.css`、`api.ts`。
- `docs/02b-contract.md`、`docs/api/openapi.yaml`、`frontend/src/shared/api/schema.d.ts`。
- `LearnTextbookServiceTest`（新增内置示例可删用例）、`TextbookTreeBuilderTest`（构造器适配）。

## 测试计划

- `cd frontend && npm run build`。
- `./gradlew :learn:test`（含 `LearnTextbookServiceTest`、`TextbookTreeBuilderTest`）。
- 人工检查教材导入表单/详情完整正文、档案信息卡片、作业详情更多操作与编辑框长按拖动、新建作业弹窗。

## 替代方案

- 前端调用导出接口拼正文：多一次请求且导出需 curate 权限，不如详情直接返回 `content`。
- 在 TasksPanel 提升 AnnotationCanvas 全部状态：改动面更大，portal 复用现有组件局部状态即可。

## 后果

- 正面：教材导入元数据更可控、正文完整可见；作业详情操作集中；编辑框拖拽稳定可用。
- 负面：详情接口返回全部章节正文，体积随教材增大；仅在管理员打开教材详情时加载，可接受。

## 提交记录

- commit-id：`93d8374`
- 提交信息：`T147-149(learn): 教材知识库、档案信息与作业详情交互调整`
