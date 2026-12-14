package com.triagedeck.platform.model;

/**
 * 可选模型的公开信息（ADR-0050）：只暴露 id/展示名/模型名，绝不包含 base-url 与 api-key。
 */
public record ModelOption(
        String id,
        String label,
        String textModel,
        String visionModel) {
}
