package com.triagedeck.learn.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 更新学习中心全局设置（ADR-0086）：OCR 退化重试次数 0/1/2。 */
public record LearnSettingUpdateRequest(
        @NotNull @Min(0) @Max(2) Integer ocrRetries) {
}
