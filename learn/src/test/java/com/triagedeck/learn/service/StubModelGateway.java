package com.triagedeck.learn.service;

import java.util.Optional;
import java.util.function.BiFunction;

import com.triagedeck.platform.model.ModelGateway;

/** 测试用模型网关：按需返回固定文本，避免真实网络调用。 */
final class StubModelGateway implements ModelGateway {

    private final boolean configured;
    private final String visionModel;
    private BiFunction<String, byte[], Optional<String>> imageReply = (prompt, image) -> Optional.empty();

    StubModelGateway(boolean configured, String visionModel) {
        this.configured = configured;
        this.visionModel = visionModel;
    }

    StubModelGateway replyImages(BiFunction<String, byte[], Optional<String>> reply) {
        this.imageReply = reply;
        return this;
    }

    @Override
    public boolean isConfigured() {
        return configured;
    }

    @Override
    public String modelName() {
        return "stub-model";
    }

    @Override
    public String visionModelName() {
        return visionModel;
    }

    @Override
    public Optional<String> completeJson(String systemPrompt, String userPrompt) {
        return Optional.empty();
    }

    @Override
    public Optional<String> describeImage(String systemPrompt, String userPrompt, byte[] image,
                                          String contentType) {
        return imageReply.apply(userPrompt, image);
    }
}
