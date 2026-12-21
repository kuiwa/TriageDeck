package com.triagedeck.learn.service;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
    private static final int SEPARATOR_HEIGHT = 24;
    private static final int MAX_COMPOSITE_HEIGHT = 5000;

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
        // 细行（h≈0.016）固定 0.015 的上下留白会把相邻题行一起裁进来，视觉模型会把红笔痕迹判到上一题（ADR-0126），
        // 这里让留白按块尺寸收缩，保证单行题块的裁图不会覆盖上下相邻题行。
        double padX = Math.min(PADDING, w * 0.05);
        double padY = Math.min(PADDING, h * 0.1);
        double left = Math.max(0, x - padX);
        double top = Math.max(0, y - padY);
        double right = Math.min(1, x + w + padX);
        double bottom = Math.min(1, y + h + padY);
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

    /** 批量重新识别用：把多个裁剪小图纵向拼成一张图，供一次 OCR（ADR-0078 #149）。 */
    public record Piece(UUID annotationId, byte[] jpeg) {
    }

    public record Region(UUID annotationId, int top, int bottom) {
    }

    public record CompositeImage(byte[] jpeg, int width, int height, List<Region> regions) {
    }

    public Optional<CompositeImage> compose(List<Piece> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            return Optional.empty();
        }
        List<BufferedImage> images = new ArrayList<>(pieces.size());
        int width = 0;
        for (Piece piece : pieces) {
            if (piece == null || piece.jpeg() == null || piece.jpeg().length == 0) {
                return Optional.empty();
            }
            BufferedImage decoded;
            try {
                decoded = ImageIO.read(new ByteArrayInputStream(piece.jpeg()));
            } catch (IOException | RuntimeException e) {
                return Optional.empty();
            }
            if (decoded == null || decoded.getWidth() <= 0 || decoded.getHeight() <= 0) {
                return Optional.empty();
            }
            images.add(decoded);
            width = Math.max(width, decoded.getWidth());
        }
        List<BufferedImage> scaled = new ArrayList<>(images.size());
        List<Region> regions = new ArrayList<>(images.size());
        int height = 0;
        for (int i = 0; i < pieces.size(); i++) {
            BufferedImage image = images.get(i);
            int targetHeight = Math.max(1, (int) Math.round((double) image.getHeight() * width / image.getWidth()));
            BufferedImage target = new BufferedImage(width, targetHeight, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = target.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, width, targetHeight);
                g.drawImage(image, 0, 0, width, targetHeight, null);
            } finally {
                g.dispose();
            }
            scaled.add(target);
            regions.add(new Region(pieces.get(i).annotationId(), height, height + targetHeight));
            height += targetHeight;
            if (i + 1 < pieces.size()) {
                height += SEPARATOR_HEIGHT;
            }
            if (height > MAX_COMPOSITE_HEIGHT) {
                return Optional.empty();
            }
        }
        BufferedImage composite = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = composite.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            for (int i = 0; i < scaled.size(); i++) {
                Region region = regions.get(i);
                g.drawImage(scaled.get(i), 0, region.top(), null);
                if (i + 1 < scaled.size()) {
                    g.setColor(new Color(229, 231, 235));
                    g.fillRect(0, region.bottom(), width, SEPARATOR_HEIGHT);
                }
            }
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(composite, "jpg", out)) {
                return Optional.empty();
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        return Optional.of(new CompositeImage(out.toByteArray(), width, height, regions));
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
