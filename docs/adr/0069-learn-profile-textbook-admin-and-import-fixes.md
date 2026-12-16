# ADR-0069 学习中心档案/教材联动、实体 ID、导出回传与知识库权限收紧

- 状态：已实施
- 日期：2026-12-16
- 影响：`:learn`（档案、教材、解析、任务编辑、接口契约）、前端学习中心、OpenAPI/契约/测试

## 背景

任务 #48、#113、#114、#115、#116、#117、#118：
1. 删除教材前没有提示正在使用它的孩子档案；删除后档案年级也没有「教材已失效」提示与修改入口。
2. 修改作业信息的教材/学科偶发 400；前端编辑元信息时切换教材会清空单元选择。
3. 删除孩子的二次确认未提示作业/错题/阶段汇总不可恢复；需确认数据库外键与落盘文件清理。
4. 用户、孩子档案、教材、章节、知识点、作业、阶段汇总需要直接展示现有 UUID 便于管理关联数据。
5. 网站导出的 `{textbook, chapters}` JSON 无法作为教材重新导入。
6. 线上「七年级上/人教版」教材误传了 PDF（75 章/69 知识点/101 切片），需要用本地 MinerU JSON 恢复 163 章/156 知识点/约 170 切片。
7. 教材知识库读写权限应收紧为仅 admin；非管理员不可见知识库，但孩子档案仍需选择教材选项。

## 决策

1. `LearnGradeView` 增加 `textbookMissing`（服务层按教材唯一键+基础年级回退判断）；`LearnProfileService.updateGrade` 与 `PUT /api/learn/children/{childId}/grades/{gradeId}` 支持教材失效后重新选择。
2. `LearnTextbookRepository.findLinkedChildren` 返回引用该教材的孩子档案；`DELETE /api/learn/textbooks/{id}?force=` 未确认引用时 409；前端删除前调用 `linked-children` 展示确认。
3. `deleteChild` 删除前收集任务 ID，数据库外键级联删除后在事务后清理落盘图片目录；前端二次确认明确「作业、错题与阶段汇总不可恢复」。
4. `LearnProfileView` 增加 `userId`（JWT subject）；前端孩子档案、教材详情、章节/知识点、作业详情、阶段汇总展示 UUID 并提供复制。
5. `ContentListTextbookParser` 兼容 `{textbook, chapters}` 形状（按嵌套层级还原标题与正文，再走现有归一化/知识点生成）。
6. 任务元信息编辑：前端切换教材时将单元重置为「未知」，保存前校验单元选择，避免 `Number("")=0` 触发后端 400；后端保持校验。
7. 教材知识库接口（列表/详情/导出/导入/解析任务）权限统一为 `learn:curate`；新增只读 `GET /api/learn/textbook-options`（`learn:read`）供孩子档案选择；前端非 admin 隐藏导航与页面。
8. #117：部署后用 `.local/MinerU_7年级-上册-语文-人教版__20261213030737.json` 重新走教材解析任务并导入覆盖线上教材，核对 163 章/156 知识点/约 170 切片（PDF 路径无标题层级导致 75 章）。

## 测试计划

- `LearnTextbookServiceTest`：有孩子引用时未 force 删除被 409 拦截、force 后可删。
- `LearnSqlIT`：`findLinkedChildren` 按教材与学期回退匹配孩子档案。
- `ContentListTextbookParserTest`：导出 `{textbook, chapters}` JSON 可重新导入。
- 前端 `npm run typecheck && npm run build`；后端 `./gradlew :learn:test`。
- 部署后线上用本地 MinerU JSON 恢复教材并核对统计。

## 替代方案

- 教材删除时级联删除孩子档案年级：会误删用户档案，不采用。
- 给教材/孩子新增可读编号列：用户确认直接展示现有 UUID，无需改 DDL。

## 后果

- 正面：删除教材/孩子风险可控，档案可感知教材失效并修改，教材导出可回传，知识库仅 admin 可见。
- 负面：需更新契约/OpenAPI；`textbookMissing` 每次查询多一次教材键查找（数据量很小）。

## 提交记录

- commit-id：`5af340f`（PR #106 squash）；测试竞态修复 `8700719`（PR #107）
- 提交信息：`T48-126(learn): 教材档案联动、OCR 完整题目与交互打印修复 (#106)`；`fix(learn): 教材解析任务先删原文件再置终态 (#107)`

## 生产验证（2026-12-16）

- 线上教材 `语文/七年级上/人民教育出版社/v2` 原为 PDF 上传（75 章/69 知识点/101 切片）；通过 `learn.kevivian.com` 上传本地 MinerU JSON 并导入覆盖后核对为 **163 章 / 156 知识点 / 170 切片**，draft 统计 `charCount=79865 / sourceChars=86252`。
- 临时导入任务已删除；旧 v1 教材仍保留（163 章/156 知识点/170 切片）。

