package com.triagedeck.learn.api;

import jakarta.validation.constraints.Size;

/** 作业专用 LLM 识别提示词（ADR-0117）；空串表示使用设置里的全局提示词。 */
public record LearnTaskPromptRequest(@Size(max = 1000) String recognizePromptExtra) {
}
