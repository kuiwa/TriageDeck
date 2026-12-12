package com.triagedeck.learn.service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 视觉模型 OCR 输出解析与重试（ADR-0042）。 */
class VisionOcrClientTest {

    @Test
    void should_parse_blocks_from_plain_json() {
        VisionOcrClient client = new VisionOcrClient(new StubModelGateway(true, "vision"), new ObjectMapper());

        List<TextbookTreeBuilder.Block> blocks = client.parseBlocks(
                "{\"blocks\":[{\"level\":1,\"text\":\"第三单元 分数\"},{\"level\":0,\"text\":\"正文\"}]}");

        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(0).level()).isEqualTo(1);
        assertThat(blocks.get(0).title()).isEqualTo("第三单元 分数");
        assertThat(blocks.get(1).level()).isZero();
        assertThat(blocks.get(1).text()).isEqualTo("正文");
    }

    @Test
    void should_tolerate_markdown_fences_and_surrounding_text() {
        VisionOcrClient client = new VisionOcrClient(new StubModelGateway(true, "vision"), new ObjectMapper());

        List<TextbookTreeBuilder.Block> blocks = client.parseBlocks(
                "识别结果如下：\n```json\n{\"blocks\":[{\"level\":2,\"text\":\"1.1 认识分数\"}]}\n```");

        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).level()).isEqualTo(2);
    }

    @Test
    void should_clamp_levels_and_drop_blank_blocks() {
        VisionOcrClient client = new VisionOcrClient(new StubModelGateway(true, "vision"), new ObjectMapper());

        List<TextbookTreeBuilder.Block> blocks = client.parseBlocks(
                "{\"blocks\":[{\"level\":9,\"text\":\"过深\"},{\"level\":-3,\"text\":\"正文\"},{\"level\":1,\"text\":\"  \"}]}");

        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(0).level()).isEqualTo(3);
        assertThat(blocks.get(1).level()).isZero();
    }

    @Test
    void should_retry_once_when_first_reply_is_unusable() {
        AtomicInteger calls = new AtomicInteger();
        StubModelGateway gateway = new StubModelGateway(true, "vision").replyImages((prompt, image) ->
                calls.incrementAndGet() == 1
                        ? Optional.of("抱歉，我无法识别")
                        : Optional.of("{\"blocks\":[{\"level\":0,\"text\":\"第二页正文\"}]}"));
        VisionOcrClient client = new VisionOcrClient(gateway, new ObjectMapper());

        List<TextbookTreeBuilder.Block> blocks = client.readPage(new byte[] {1, 2, 3}, 2);

        assertThat(calls).hasValue(2);
        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).text()).isEqualTo("第二页正文");
    }

    @Test
    void should_be_unavailable_when_vision_model_is_blank() {
        VisionOcrClient client = new VisionOcrClient(new StubModelGateway(true, " "), new ObjectMapper());

        assertThat(client.isAvailable()).isFalse();
    }

    @Test
    void should_be_unavailable_when_gateway_is_not_configured() {
        VisionOcrClient client = new VisionOcrClient(new StubModelGateway(false, "vision"), new ObjectMapper());

        assertThat(client.isAvailable()).isFalse();
    }
}
