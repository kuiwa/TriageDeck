package com.triagedeck.learn.api;

import java.util.UUID;

/** 标注视图：坐标是相对图片宽高的归一化值（0..1）。 */
public record LearnAnnotationView(
        UUID id,
        UUID imageId,
        double x,
        double y,
        double w,
        double h,
        String label,
        String errorType,
        UUID chapterId,
        String chapterPath,
        UUID knowledgePointId,
        String knowledgePointName,
        double confidence,
        String source) {
}
