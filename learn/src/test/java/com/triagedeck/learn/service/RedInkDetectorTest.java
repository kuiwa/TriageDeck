package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RedInkDetectorTest {

    private final RedInkDetector detector = new RedInkDetector(true, 1024);

    @Test
    void should_detect_red_cross_with_reasonable_box() throws IOException {
        BufferedImage image = white(400, 400);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(220, 30, 30));
        g.fillRect(180, 100, 12, 80);
        g.fillRect(150, 130, 70, 12);
        g.dispose();

        Optional<RedInkDetector.Result> result = detector.detect(png(image), "image/png");

        assertThat(result).isPresent();
        assertThat(result.get().hasRed()).isTrue();
        RedInkDetector.Box box = result.get().clusters().get(0);
        assertThat(box.x()).isBetween(0.30, 0.45);
        assertThat(box.y()).isBetween(0.20, 0.30);
        assertThat(box.w()).isBetween(0.10, 0.30);
        assertThat(box.h()).isBetween(0.15, 0.35);
    }

    @Test
    void should_not_report_red_for_grayscale_page() throws IOException {
        BufferedImage image = white(300, 300);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.DARK_GRAY);
        g.fillRect(20, 20, 100, 20);
        g.dispose();

        assertThat(detector.detect(png(image), "image/png")).get()
                .extracting(RedInkDetector.Result::hasRed).isEqualTo(false);
    }

    @Test
    void should_filter_full_page_red_border() throws IOException {
        BufferedImage image = white(300, 300);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(220, 30, 30));
        g.fillRect(0, 0, 300, 20);
        g.fillRect(0, 280, 300, 20);
        g.fillRect(0, 0, 20, 300);
        g.fillRect(280, 0, 20, 300);
        g.dispose();

        assertThat(detector.detect(png(image), "image/png")).get()
                .extracting(RedInkDetector.Result::hasRed).isEqualTo(false);
    }

    @Test
    void should_filter_tiny_noise_dot() throws IOException {
        BufferedImage image = white(400, 400);
        image.setRGB(200, 200, new Color(220, 30, 30).getRGB());

        assertThat(detector.detect(png(image), "image/png")).get()
                .extracting(RedInkDetector.Result::hasRed).isEqualTo(false);
    }

    @Test
    void should_return_empty_when_disabled_or_unsupported() {
        RedInkDetector disabled = new RedInkDetector(false, 1024);
        assertThat(disabled.detect(new byte[] { 1, 2, 3 }, "image/png")).isEmpty();
        assertThat(detector.detect(new byte[] { 1, 2, 3 }, "image/webp")).isEmpty();
        assertThat(detector.detect(new byte[0], "image/png")).isEmpty();
    }

    private static BufferedImage white(int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.dispose();
        return image;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
