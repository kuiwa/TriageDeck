package com.triagedeck.learn.service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import javax.imageio.ImageIO;

import com.triagedeck.learn.config.LearnProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 红迹规则（ADR-0050 §0.2）：纯像素扫描，判断页面上是否存在老师红色批改痕迹，
 * 并返回归一化后的红迹簇框。零依赖、零成本。
 *
 * <p>它只作为过滤证据：有红迹的页面可以丢弃「无红迹覆盖」的模型框，并把未被覆盖的红迹补成候选；
 * 检测不到红迹或图片无法解码时返回 empty，调用方不做过滤，避免误杀铅笔/蓝笔批改。</p>
 */
@Component
public class RedInkDetector {

    public record Box(double x, double y, double w, double h) {
        double right() {
            return x + w;
        }

        double bottom() {
            return y + h;
        }
    }

    public record Result(List<Box> clusters) {
        public boolean hasRed() {
            return !clusters.isEmpty();
        }
    }

    private static final int CELL = 4;
    private static final double MIN_AREA_RATIO = 0.0002;
    private static final double MAX_BBOX_RATIO = 0.55;
    private static final double MERGE_GAP = 0.02;

    private final boolean enabled;
    private final int maxEdge;

    @Autowired
    public RedInkDetector(LearnProperties properties) {
        this(properties.getRedInk().isEnabled(), properties.getRedInk().getMaxEdge());
    }

    RedInkDetector(boolean enabled, int maxEdge) {
        this.enabled = enabled;
        this.maxEdge = Math.max(maxEdge, 256);
    }

    public Optional<Result> detect(byte[] original, String contentType) {
        if (!enabled || original == null || original.length == 0) {
            return Optional.empty();
        }
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (!"image/jpeg".equals(type) && !"image/png".equals(type)) {
            return Optional.empty();
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(original));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return Optional.empty();
        }
        BufferedImage scaled = scaleDown(image);
        List<Box> components = components(scaled);
        return Optional.of(new Result(cluster(components)));
    }

    private BufferedImage scaleDown(BufferedImage source) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        if (longest <= maxEdge) {
            return source;
        }
        double ratio = (double) maxEdge / longest;
        int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
        int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private List<Box> components(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        int gridW = (width + CELL - 1) / CELL;
        int gridH = (height + CELL - 1) / CELL;
        int[] counts = new int[gridW * gridH];
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            int gy = y / CELL;
            for (int x = 0; x < width; x++) {
                if (isRed(row[x])) {
                    counts[(x / CELL) + gy * gridW]++;
                }
            }
        }
        boolean[] visited = new boolean[counts.length];
        List<Box> boxes = new ArrayList<>();
        long pagePixels = (long) width * height;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int start = 0; start < counts.length; start++) {
            if (counts[start] == 0 || visited[start]) {
                continue;
            }
            queue.clear();
            queue.add(start);
            visited[start] = true;
            int minX = gridW;
            int minY = gridH;
            int maxX = -1;
            int maxY = -1;
            int redPixels = 0;
            while (!queue.isEmpty()) {
                int index = queue.poll();
                int gx = index % gridW;
                int gy = index / gridW;
                redPixels += counts[index];
                minX = Math.min(minX, gx);
                maxX = Math.max(maxX, gx);
                minY = Math.min(minY, gy);
                maxY = Math.max(maxY, gy);
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) {
                            continue;
                        }
                        int nx = gx + dx;
                        int ny = gy + dy;
                        if (nx < 0 || ny < 0 || nx >= gridW || ny >= gridH) {
                            continue;
                        }
                        int next = nx + ny * gridW;
                        if (!visited[next] && counts[next] > 0) {
                            visited[next] = true;
                            queue.add(next);
                        }
                    }
                }
            }
            int x0 = minX * CELL;
            int y0 = minY * CELL;
            int x1 = Math.min((maxX + 1) * CELL, width);
            int y1 = Math.min((maxY + 1) * CELL, height);
            double bboxRatio = (double) (x1 - x0) * (y1 - y0) / pagePixels;
            double redRatio = (double) redPixels / pagePixels;
            if (redRatio < MIN_AREA_RATIO || bboxRatio > MAX_BBOX_RATIO) {
                continue;
            }
            boxes.add(new Box((double) x0 / width, (double) y0 / height,
                    (double) (x1 - x0) / width, (double) (y1 - y0) / height));
        }
        return boxes;
    }

    private static boolean isRed(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return r >= 80
                && r - Math.max(g, b) >= 40
                && r >= 1.35 * g
                && r >= 1.35 * b;
    }

    private static List<Box> cluster(List<Box> boxes) {
        List<Box> merged = new ArrayList<>(boxes);
        boolean changed = true;
        while (changed) {
            changed = false;
            outer:
            for (int i = 0; i < merged.size(); i++) {
                for (int j = i + 1; j < merged.size(); j++) {
                    Box a = merged.get(i);
                    Box b = merged.get(j);
                    double gapX = Math.max(0, Math.max(a.x() - b.right(), b.x() - a.right()));
                    double gapY = Math.max(0, Math.max(a.y() - b.bottom(), b.y() - a.bottom()));
                    if (gapX <= MERGE_GAP && gapY <= MERGE_GAP) {
                        double x0 = Math.min(a.x(), b.x());
                        double y0 = Math.min(a.y(), b.y());
                        double x1 = Math.max(a.right(), b.right());
                        double y1 = Math.max(a.bottom(), b.bottom());
                        merged.set(i, new Box(x0, y0, x1 - x0, y1 - y0));
                        merged.remove(j);
                        changed = true;
                        break outer;
                    }
                }
            }
        }
        merged.sort(Comparator.comparingDouble(Box::y).thenComparingDouble(Box::x));
        return merged;
    }
}
