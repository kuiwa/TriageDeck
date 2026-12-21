package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnImageCropperTest {

    private final LearnImageCropper cropper = new LearnImageCropper();

    @Test
    void should_crop_region_and_scale_down() throws IOException {
        byte[] source = png(1600, 800);
        var cropped = cropper.crop(source, 0.1, 0.2, 0.3, 0.5);
        assertThat(cropped).isPresent();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(cropped.get()));
        assertThat(image).isNotNull();
        assertThat(Math.max(image.getWidth(), image.getHeight())).isLessThanOrEqualTo(768);
        assertThat(image.getRGB(2, 2) & 0xFF).isEqualTo(255); // 输出 JPEG 为 RGB
    }

    @Test
    void should_not_include_adjacent_lines_for_thin_blocks() throws IOException {
        byte[] source = png(1600, 1000);
        // 单行题块 y=0.40, h=0.02，上下紧邻题行（0.38-0.40 / 0.42-0.44）；裁图高度应远小于固定 0.015 留白的 50px
        byte[] cropped = cropper.crop(source, 0.1, 0.40, 0.8, 0.02).orElseThrow();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(cropped));
        assertThat(image).isNotNull();
        assertThat(image.getHeight()).isLessThanOrEqualTo(30);
    }

    @Test
    void should_return_empty_for_invalid_input() {
        assertThat(cropper.crop(new byte[0], 0.1, 0.1, 0.2, 0.2)).isEmpty();
        assertThat(cropper.crop(new byte[] {1, 2, 3}, 0.1, 0.1, 0.2, 0.2)).isEmpty();
        assertThat(cropper.crop(new byte[] {1, 2, 3}, 0.9, 0.9, 0.5, 0.5)).isEmpty();
    }

    @Test
    void should_compose_multiple_crops_vertically_with_separators() throws IOException {
        byte[] source = png(1600, 800);
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        byte[] first = cropper.crop(source, 0.05, 0.05, 0.4, 0.3).orElseThrow();
        byte[] second = cropper.crop(source, 0.1, 0.5, 0.5, 0.4).orElseThrow();
        var composite = cropper.compose(List.of(
                new LearnImageCropper.Piece(firstId, first),
                new LearnImageCropper.Piece(secondId, second)));
        assertThat(composite).isPresent();
        var image = composite.get();
        assertThat(image.regions()).hasSize(2);
        assertThat(image.regions().get(0).annotationId()).isEqualTo(firstId);
        assertThat(image.regions().get(1).annotationId()).isEqualTo(secondId);
        assertThat(image.regions().get(1).top()).isGreaterThan(image.regions().get(0).bottom());
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image.jpeg()));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(image.width());
        assertThat(decoded.getHeight()).isEqualTo(image.height());
    }

    private static byte[] png(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
