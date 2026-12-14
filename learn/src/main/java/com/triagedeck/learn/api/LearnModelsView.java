package com.triagedeck.learn.api;

import java.util.List;

import com.triagedeck.platform.model.ModelOption;

/** 前端模型选择列表（ADR-0050 §0.4）：只含 id/展示名/模型名，不含 base-url 与密钥。 */
public record LearnModelsView(String defaultModelId, List<ModelOption> items) {
}
