# ADR-0123 标记框重新识别改为匹配已保存的 OCR/试卷内容（不重跑 OCR、不调模型）

- 状态：已实施
- 日期：2026-12-21
- 影响：`LearnAnalysisService.recognizeBoxes`、契约 #71/#72

## 背景

「重新识别」原先每次都重新裁剪图片并再调用一次 DeepSeek OCR；OCR 返回空/失败时页面只报错（ADR-0122 修复后显示「未能识别该框文字」）。
实际上识别时已保存每页 OCR 文本块（`learn_task_image.ocr_blocks_json`，含 0..1 归一化坐标），
且结构化试卷文档（`exam document`）也保存了每块坐标与文字；标注框本来就按这些内容绘制，按坐标即可取回题目文字。

## 决策

`recognizeBoxes`（#71 单框 / #72 批量共用）改为纯本地匹配，不调用 OCR 也不调用视觉模型：
1. 先取该页已保存的 OCR 文本块，经 `QuestionBlockGrouper` 聚合成题块，用框坐标按重叠匹配
   （块面积覆盖 ≥25% 或框面积覆盖 ≥25% 视为命中；多块命中按保存的阅读顺序拼接；无满足阈值但有重叠时取重叠面积最大的块）；
2. 未命中再取结构化试卷该页的所有文字块（decorations/intro/shared/questions，含人工编辑后的文本），用同一规则匹配；
3. 仍未命中返回失败（单框 400，批量 `items[].message`）：「未找到该框对应的题目文字，请手动修改题目」，不覆盖原文本。

## 契约/代码改动清单

- 后端：`LearnAnalysisService.recognizeBoxes`（重写为本地匹配）、新增 `storedOcrBlocks`/`storedDocumentBlocks`/`addDocumentBlocks`/`matchingText`，移除旧的裁剪拼图重跑 OCR 逻辑
- 文档：`docs/02b-contract.md` #71/#72
- 测试：新增 `LearnAnalysisBoxMatchTest`（单块命中、多块拼接、无阈值命中取最大重叠、完全无重叠返回空）

## 测试计划

- `./gradlew :learn:test --tests '*LearnAnalysisBoxMatchTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- 手动验证：在已识别任务中点击已有标注框「重新识别」，题目文字直接从已存 OCR/试卷内容取回，不再出现 OCR 调用；框在空白区域时提示未找到对应文字。

## 后果

- 正面：重新识别不再依赖网络/模型，稳定、快速且不消耗额度；识别结果确定性高。
- 负面：旧任务该页 OCR 为空且无结构化试卷内容时无法匹配，需要手动改题；框被拖到未识别过的区域也不会"新识别"文字。

## 提交记录

- commit-id：6d1e7d9
- 提交信息：`feat(learn): 标记框重新识别改为匹配已存 OCR 与试卷内容 [ai-generated]`
