# ADR-0126 题块裁图留白按块尺寸收缩（修复标记题号与位置错位）

- 状态：已实施
- 日期：2026-12-22
- 影响：`LearnImageCropper.crop`

## 背景

作业详情中第 38 题错题标记位置实际落在第 39 题行上（y=0.737 对应 OCR 块 `(C) 39. A. similar...`），
但视觉模型返回的 label 是「第38题选项B被红笔圈出并打叉」、stem 是「38. A. always...」。
排查页 OCR 块（`ocr_blocks_json`）：
- 第 38 题行：y=0.721, h=0.016；第 39 题行：y=0.737, h=0.016；第 40 题行：y=0.753, h=0.016（相邻行首尾相接）。
- `LearnImageCropper.crop` 固定上下留白 `PADDING=0.015`，对 h=0.016 的单行块把裁图范围扩成 0.722~0.768，
  同时包含第 38、39、40 三行；视觉模型在裁图里看到多行，把红笔圈错归到第 38 题。

因此「位置误差」并非 OCR 坐标错，标注框本身就是第 39 题的 OCR 块坐标，错的是模型对裁图题号的归属与回填的 stem。

## 决策

`LearnImageCropper.crop` 的留白按块尺寸收缩：`padX = min(0.015, w*0.05)`、`padY = min(0.015, h*0.1)`。
- 细行块（h=0.016）上下留白变为 0.0016（约原 1/9），裁图只覆盖本行，不再包含上下相邻题行；
- 大块（多行段落、表格、图片）留白保持原行为（h 足够大时仍为 0.015）。

## 契约/代码改动清单

- `learn/src/main/java/com/triagedeck/learn/service/LearnImageCropper.java`
- 测试：`LearnImageCropperTest.should_not_include_adjacent_lines_for_thin_blocks`

## 测试计划

- `./gradlew :learn:test --tests '*LearnImageCropperTest*'`
- `python3 .github/skills/local-pipeline-test/scripts/run_master_pipeline_test.py`
- 手动验证：重新识别后第 39 题的标记 label/stem 为第 39 题，不再出现标 38 题但框在 39 题上的情况。

## 后果

- 正面：逐框裁图只包含目标题行，模型题号归属准确；顺带减少图片 token。
- 负面：细行块上下留白变薄，若 OCR 框本身偏紧可能裁掉少量笔画（OCR 框通常已覆盖整行字形，风险低）。

## 提交记录

- commit-id：885f833
- 提交信息：`fix(learn): 题块裁图留白按尺寸收缩，避免相邻题行误判 [ai-generated]`
