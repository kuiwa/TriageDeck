package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 把模型结果、红迹簇与 OCR 文本合并为最终标注（ADR-0050 §0.2）。
 *
 * <p>规则：页面检出红迹时，丢弃与任何红迹都不相交的模型框（误报），把未被覆盖的红迹补成
 * 待确认候选（置信度 0.55）；页面没有红迹时不过滤模型框（保护铅笔/蓝笔批改）。
 * 每个框的题干优先用框内 OCR 文本覆盖。</p>
 */
final class AnnotationMerger {

    static final double RED_CONFIDENCE = 0.55;
    private static final double EXPAND = 0.02;
    private static final double COVER_RATIO = 0.3;

    private AnnotationMerger() {
    }

    static List<ModelAnnotationParser.Item> merge(List<ModelAnnotationParser.Item> modelItems,
                                                  Optional<RedInkDetector.Result> redInk,
                                                  DeepSeekOcrClient.Result ocr) {
        List<ModelAnnotationParser.Item> items = new ArrayList<>(modelItems == null ? List.of() : modelItems);
        boolean redPage = redInk.isPresent() && redInk.get().hasRed();
        List<RedInkDetector.Box> clusters = redPage ? redInk.get().clusters() : List.of();
        if (redPage) {
            items.removeIf(item -> clusters.stream().noneMatch(cluster -> intersects(itemBox(item), cluster)));
        }
        // #65：模型框有时整体偏上；用框内 OCR 文本块校正上边沿，再把相交的红迹簇并入框内。
        List<ModelAnnotationParser.Item> refined = new ArrayList<>(items.size());
        for (ModelAnnotationParser.Item item : items) {
            RedInkDetector.Box box = refineBox(itemBox(item), clusters, ocr);
            if (sameBox(box, itemBox(item))) {
                refined.add(item);
            } else {
                refined.add(new ModelAnnotationParser.Item(box.x(), box.y(), box.w(), box.h(),
                        item.label(), item.errorType(), item.questionType(), item.stem(), item.confidence()));
            }
        }
        items = refined;
        if (redPage) {
            for (RedInkDetector.Box cluster : clusters) {
                boolean covered = items.stream().anyMatch(item -> covers(itemBox(item), cluster));
                if (!covered) {
                    RedInkDetector.Box box = padded(cluster);
                    String stem = ocrTextIn(ocr, box);
                    items.add(new ModelAnnotationParser.Item(box.x(), box.y(), box.w(), box.h(),
                            "疑似错题（红迹标记）", AnnotationErrorTypes.OTHER, QuestionTypes.UNKNOWN,
                            truncate(stem, 500), RED_CONFIDENCE));
                }
            }
        }
        if (ocr != null && !ocr.blocks().isEmpty()) {
            for (int i = 0; i < items.size(); i++) {
                ModelAnnotationParser.Item item = items.get(i);
                RedInkDetector.Box box = itemBox(item);
                String text = ocrTextIn(ocr, box);
                if (!text.isBlank() && !text.equals(item.stem())) {
                    items.set(i, new ModelAnnotationParser.Item(item.x(), item.y(), item.w(), item.h(),
                            item.label(), item.errorType(), item.questionType(),
                            truncate(text, 500), item.confidence()));
                }
            }
        }
        return ModelAnnotationParser.normalize(items);
    }

    private static boolean sameBox(RedInkDetector.Box a, RedInkDetector.Box b) {
        return Math.abs(a.x() - b.x()) < 1e-6 && Math.abs(a.y() - b.y()) < 1e-6
                && Math.abs(a.w() - b.w()) < 1e-6 && Math.abs(a.h() - b.h()) < 1e-6;
    }

    /**
     * 框位置校正：若框上边沿明显高于框内 OCR 文本的首行，按首行下移（纠正整体偏上）；
     * 再与相交的红迹簇取并集，保证批改痕迹落在框内。增长过大时放弃，避免把相邻题框进来。
     */
    private static RedInkDetector.Box refineBox(RedInkDetector.Box original,
                                                List<RedInkDetector.Box> clusters,
                                                DeepSeekOcrClient.Result ocr) {
        RedInkDetector.Box result = original;
        RedInkDetector.Box expanded = expand(original);
        if (ocr != null && !ocr.blocks().isEmpty()) {
            double textTop = Double.MAX_VALUE;
            for (OcrMarkupParser.Block block : ocr.blocks()) {
                if (block.w() <= 0 || block.h() <= 0) {
                    continue;
                }
                RedInkDetector.Box blockBox = new RedInkDetector.Box(block.x(), block.y(), block.w(), block.h());
                double cx = block.x() + block.w() / 2;
                double cy = block.y() + block.h() / 2;
                boolean centerIn = cx >= expanded.x() && cx <= expanded.right()
                        && cy >= expanded.y() && cy <= expanded.bottom();
                if (centerIn || overlapArea(expanded, blockBox) > 0) {
                    textTop = Math.min(textTop, block.y());
                }
            }
            if (textTop < Double.MAX_VALUE) {
                double delta = textTop - original.y() - 0.005;
                if (delta > 0.015 && delta <= 0.25 && original.y() + original.h() + delta <= 1.0) {
                    result = new RedInkDetector.Box(original.x(), original.y() + delta,
                            original.w(), original.h());
                }
            }
        }
        RedInkDetector.Box beforeUnion = result;
        List<RedInkDetector.Box> matched = clusters.stream()
                .filter(cluster -> intersects(original, cluster) || intersects(beforeUnion, cluster))
                .toList();
        if (!matched.isEmpty()) {
            double x0 = result.x();
            double y0 = result.y();
            double x1 = result.right();
            double y1 = result.bottom();
            for (RedInkDetector.Box cluster : matched) {
                RedInkDetector.Box pad = padded(cluster);
                x0 = Math.min(x0, pad.x());
                y0 = Math.min(y0, pad.y());
                x1 = Math.max(x1, pad.right());
                y1 = Math.max(y1, pad.bottom());
            }
            double height = y1 - y0;
            double width = x1 - x0;
            if (height <= original.h() * 1.6 && width <= original.w() * 1.4) {
                result = new RedInkDetector.Box(Math.max(0, x0), Math.max(0, y0),
                        Math.min(1 - Math.max(0, x0), width), Math.min(1 - Math.max(0, y0), height));
            }
        }
        return result;
    }

    private static RedInkDetector.Box itemBox(ModelAnnotationParser.Item item) {
        return new RedInkDetector.Box(item.x(), item.y(), item.w(), item.h());
    }

    private static boolean intersects(RedInkDetector.Box a, RedInkDetector.Box b) {
        return overlapArea(expand(a), b) > 0;
    }

    /** 红迹簇是否已被某个框覆盖：簇中心落在框内，或框覆盖了簇面积的 30% 以上。 */
    private static boolean covers(RedInkDetector.Box item, RedInkDetector.Box cluster) {
        RedInkDetector.Box expanded = expand(item);
        double cx = cluster.x() + cluster.w() / 2;
        double cy = cluster.y() + cluster.h() / 2;
        if (cx >= expanded.x() && cx <= expanded.right()
                && cy >= expanded.y() && cy <= expanded.bottom()) {
            return true;
        }
        double clusterArea = cluster.w() * cluster.h();
        return clusterArea > 0 && overlapArea(expanded, cluster) / clusterArea >= COVER_RATIO;
    }

    private static String ocrTextIn(DeepSeekOcrClient.Result ocr, RedInkDetector.Box box) {
        if (ocr == null || ocr.blocks().isEmpty()) {
            return "";
        }
        RedInkDetector.Box expanded = expand(box);
        List<OcrMarkupParser.Block> hits = ocr.blocks().stream()
                .filter(block -> {
                    RedInkDetector.Box blockBox = new RedInkDetector.Box(block.x(), block.y(),
                            block.w(), block.h());
                    double cx = block.x() + block.w() / 2;
                    double cy = block.y() + block.h() / 2;
                    boolean centerIn = cx >= expanded.x() && cx <= expanded.right()
                            && cy >= expanded.y() && cy <= expanded.bottom();
                    return centerIn || overlapArea(expanded, blockBox) > 0;
                })
                .sorted(Comparator.comparingDouble(OcrMarkupParser.Block::y)
                        .thenComparingDouble(OcrMarkupParser.Block::x))
                .toList();
        StringBuilder sb = new StringBuilder();
        for (OcrMarkupParser.Block block : hits) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(block.text());
        }
        return sb.toString().strip();
    }

    private static RedInkDetector.Box expand(RedInkDetector.Box box) {
        return padded(box);
    }

    private static RedInkDetector.Box padded(RedInkDetector.Box box) {
        double x = Math.max(0, box.x() - EXPAND);
        double y = Math.max(0, box.y() - EXPAND);
        double w = Math.max(0.01, Math.min(1 - x, box.w() + EXPAND * 2));
        double h = Math.max(0.01, Math.min(1 - y, box.h() + EXPAND * 2));
        return new RedInkDetector.Box(x, y, w, h);
    }

    private static double overlapArea(RedInkDetector.Box a, RedInkDetector.Box b) {
        double left = Math.max(a.x(), b.x());
        double top = Math.max(a.y(), b.y());
        double right = Math.min(a.right(), b.right());
        double bottom = Math.min(a.bottom(), b.bottom());
        return Math.max(0, right - left) * Math.max(0, bottom - top);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
