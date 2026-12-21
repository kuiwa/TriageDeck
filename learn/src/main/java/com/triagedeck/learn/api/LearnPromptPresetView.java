package com.triagedeck.learn.api;

/** 全局识别提示词预设（ADR-0118）：可保存多条，选择其中一条生效。 */
public record LearnPromptPresetView(String id, String name, String content) {
}
