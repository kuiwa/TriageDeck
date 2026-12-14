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
        if (redPage) {
            List<RedInkDetector.Box> clusters = redInk.get().clusters();
            items.removeIf(item -> clusters.stream().noneMatch(cluster -> intersects(itemBox(item), cluster)));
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
