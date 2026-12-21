package com.triagedeck.learn.api;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 更新学习中心全局设置（ADR-0086 / ADR-0101 / ADR-0118）：OCR 重试次数 0/1/2；
 * 识别提示词支持多条预设并指定生效项（兼容旧的单条 recognizePromptExtra 字段）。
 */
public record LearnSettingUpdateRequest(
        @NotNull @Min(0) @Max(2) Integer ocrRetries,
        @Size(max = 1000) String recognizePromptExtra,
        @Size(max = 64) String recognizePromptActiveId,
        List<@Valid PromptPreset> recognizePromptPresets) {

    public record PromptPreset(
            @Size(max = 64) String id,
            @Size(max = 50) String name,
            @Size(max = 1000) String content) {
    }
}
