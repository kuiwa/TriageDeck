package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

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
    void should_return_empty_for_invalid_input() {
        assertThat(cropper.crop(new byte[0], 0.1, 0.1, 0.2, 0.2)).isEmpty();
        assertThat(cropper.crop(new byte[] {1, 2, 3}, 0.1, 0.1, 0.2, 0.2)).isEmpty();
        assertThat(cropper.crop(new byte[] {1, 2, 3}, 0.9, 0.9, 0.5, 0.5)).isEmpty();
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
