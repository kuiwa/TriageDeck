package com.triagedeck.learn.api;

import java.util.List;

/** 学习中心全局设置（ADR-0086 / ADR-0101 / ADR-0118）：OCR 重试次数与多条识别提示词预设。 */
public record LearnSettingView(
        int ocrRetries,
        String recognizePromptExtra,
        String recognizePromptActiveId,
        List<LearnPromptPresetView> recognizePromptPresets) {

    public LearnSettingView(int ocrRetries, String recognizePromptExtra) {
        this(ocrRetries, recognizePromptExtra, "", recognizePromptExtra == null || recognizePromptExtra.isBlank()
                ? List.of()
                : List.of(new LearnPromptPresetView("legacy", "默认提示词", recognizePromptExtra)));
    }
}
