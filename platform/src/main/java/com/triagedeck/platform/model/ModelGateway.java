package com.triagedeck.platform.model;

import java.util.List;
import java.util.Optional;

/**
 * 大模型能力的唯一抽象（跨模块只读端口）。
 *
 * <p>放在 {@code platform} 是为了让业务模块（如 {@code learn}）在不直接依赖 {@code ai} 模块的
 * 前提下使用模型能力（AGENTS §3：跨模块只允许显式暴露的只读接口）。实现由 {@code ai} 模块提供，
 * 未配置或调用失败时一律返回 {@link Optional#empty()}，由调用方决定降级策略。</p>
 *
 * <p>该接口只能生成文本，不提供任何写操作（AGENTS §2.1.8）。</p>
 */
public interface ModelGateway {

    /** 是否已配置可用的模型（enabled、非 mock、base-url 与 api-key 齐全）。 */
    boolean isConfigured();

    /** 当前文本模型名（用于落库/展示，不代表一定可用）。 */
    String modelName();

    /** 当前视觉模型名；未配置返回空串。 */
    String visionModelName();

    /** 纯文本补全，返回模型输出的 JSON/文本。 */
    Optional<String> completeJson(String systemPrompt, String userPrompt);

    /**
     * 图片理解：把图片以 data URL 形式交给视觉模型，返回模型输出文本。
     * 未配置视觉模型时返回 empty（调用方降级为人工标注）。
     */
    Optional<String> describeImage(String systemPrompt, String userPrompt, byte[] image, String contentType);

    /** 可选模型列表（无密钥、无 base-url）；为空时前端不显示模型选择（ADR-0050 §0.4）。 */
    default List<ModelOption> availableModels() {
        return List.of();
    }

    /** 默认模型 id；未配置模型时为空串。 */
    default String defaultModelId() {
        return "";
    }

    /** 指定模型是否可用；默认忽略 modelId，兼容只支持单模型的实现。 */
    default boolean isConfigured(String modelId) {
        return isConfigured();
    }

    /** 指定模型的文本模型名。 */
    default String modelName(String modelId) {
        return modelName();
    }

    /** 指定模型的视觉模型名。 */
    default String visionModelName(String modelId) {
        return visionModelName();
    }

    /** 指定模型的纯文本补全；默认忽略 modelId。 */
    default Optional<String> completeJson(String modelId, String systemPrompt, String userPrompt) {
        return completeJson(systemPrompt, userPrompt);
    }

    /** 指定模型的图片理解；默认忽略 modelId。 */
    default Optional<String> describeImage(String modelId, String systemPrompt, String userPrompt,
                                           byte[] image, String contentType) {
        return describeImage(systemPrompt, userPrompt, image, contentType);
    }
}
