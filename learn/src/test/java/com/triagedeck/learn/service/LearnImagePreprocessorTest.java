package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LearnImagePreprocessorTest {

    @Test
    void should_return_original_when_within_limit_and_no_orientation() throws IOException {
        byte[] jpeg = jpegOf(20, 10);
        byte[] prepared = new LearnImagePreprocessor(2048).prepare(jpeg, "image/jpeg");

        assertThat(prepared).isSameAs(jpeg);
    }

    @Test
    void should_scale_long_edge_down() throws IOException {
        byte[] jpeg = jpegOf(3000, 1000);

        byte[] prepared = new LearnImagePreprocessor(1000).prepare(jpeg, "image/jpeg");
        BufferedImage result = decode(prepared);

        assertThat(result.getWidth()).isEqualTo(1000);
        assertThat(result.getHeight()).isBetween(333, 334);
    }

    @Test
    void should_apply_exif_orientation_before_scaling() throws IOException {
        byte[] jpeg = withExifOrientation(jpegOf(40, 20), 6);

        byte[] prepared = new LearnImagePreprocessor(2048).prepare(jpeg, "image/jpeg");
        BufferedImage result = decode(prepared);

        assertThat(result.getWidth()).isEqualTo(20);
        assertThat(result.getHeight()).isEqualTo(40);
    }

    @Test
    void should_pass_through_webp_and_undecodable_bytes() {
        LearnImagePreprocessor preprocessor = new LearnImagePreprocessor(2048);
        byte[] webp = { 1, 2, 3, 4 };
        byte[] junk = "not an image".getBytes();

        assertThat(preprocessor.prepare(webp, "image/webp")).isSameAs(webp);
        assertThat(preprocessor.prepare(junk, "image/jpeg")).isSameAs(junk);
        assertThat(preprocessor.prepare(new byte[0], "image/jpeg")).isEmpty();
    }

    private static byte[] jpegOf(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, Math.max(1, width / 2), height);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", out);
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        assertThat(image).isNotNull();
        return image;
    }

    /** 在 SOI 后插入一个只含 Orientation 的 EXIF APP1 段（小端 TIFF）。 */
    private static byte[] withExifOrientation(byte[] jpeg, int orientation) {
        byte[] segment = {
                (byte) 0xFF, (byte) 0xE1, 0x00, 0x22,
                'E', 'x', 'i', 'f', 0, 0,
                'I', 'I', 42, 0, 8, 0, 0, 0,
                1, 0,
                0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) orientation, 0, 0, 0,
                0, 0, 0, 0
        };
        byte[] result = new byte[jpeg.length + segment.length];
        result[0] = jpeg[0];
        result[1] = jpeg[1];
        System.arraycopy(segment, 0, result, 2, segment.length);
        System.arraycopy(jpeg, 2, result, 2 + segment.length, jpeg.length - 2);
        return result;
    }
}
