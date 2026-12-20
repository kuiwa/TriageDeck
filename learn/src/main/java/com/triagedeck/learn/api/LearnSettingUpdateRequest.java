package com.triagedeck.learn.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 更新学习中心全局设置（ADR-0086 / ADR-0101）：OCR 重试次数 0/1/2，识别补充提示词可选（≤1000 字）。 */
public record LearnSettingUpdateRequest(
        @NotNull @Min(0) @Max(2) Integer ocrRetries,
        @Size(max = 1000) String recognizePromptExtra) {
}
