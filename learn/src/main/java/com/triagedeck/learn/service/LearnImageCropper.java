package com.triagedeck.learn.service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.springframework.stereotype.Component;

/**
 * 从整页图片中裁剪单个题块（含少量内边距），供逐块模型判定使用（ADR-0052）。
 * 输出长边不超过 768 的 JPEG，以显著降低图片 token。
 */
@Component
public class LearnImageCropper {

    private static final double PADDING = 0.015;
    private static final int MAX_EDGE = 768;

    public Optional<byte[]> crop(byte[] preparedImage, double x, double y, double w, double h) {
        if (preparedImage == null || preparedImage.length == 0) {
            return Optional.empty();
        }
        BufferedImage source;
        try {
            source = ImageIO.read(new ByteArrayInputStream(preparedImage));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return Optional.empty();
        }
        double left = Math.max(0, x - PADDING);
        double top = Math.max(0, y - PADDING);
        double right = Math.min(1, x + w + PADDING);
        double bottom = Math.min(1, y + h + PADDING);
        if (right <= left || bottom <= top) {
            return Optional.empty();
        }
        int px = (int) Math.floor(left * source.getWidth());
        int py = (int) Math.floor(top * source.getHeight());
        int pw = (int) Math.ceil((right - left) * source.getWidth());
        int ph = (int) Math.ceil((bottom - top) * source.getHeight());
        pw = Math.max(1, Math.min(pw, source.getWidth() - px));
        ph = Math.max(1, Math.min(ph, source.getHeight() - py));
        if (pw < 4 || ph < 4) {
            return Optional.empty();
        }
        BufferedImage cropped = source.getSubimage(px, py, pw, ph);
        BufferedImage target = scaleDown(cropped);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(target, "jpg", out)) {
                return Optional.empty();
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        return Optional.of(out.toByteArray());
    }

    private BufferedImage scaleDown(BufferedImage source) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        if (longest <= MAX_EDGE) {
            BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = copy.createGraphics();
            try {
                g.drawImage(source, 0, 0, null);
            } finally {
                g.dispose();
            }
            return copy;
        }
        double ratio = (double) MAX_EDGE / longest;
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return target;
    }
}
