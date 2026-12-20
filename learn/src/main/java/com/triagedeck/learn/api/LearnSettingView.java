package com.triagedeck.learn.api;

/** 学习中心全局设置（ADR-0086 / ADR-0101）：OCR 重试次数与识别补充提示词。 */
public record LearnSettingView(int ocrRetries, String recognizePromptExtra) {

    public LearnSettingView(int ocrRetries) {
        this(ocrRetries, "");
    }
}
