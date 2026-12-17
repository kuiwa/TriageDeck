package com.triagedeck.learn.api;

import java.util.UUID;

/**
 * 标注视图：坐标是相对图片宽高的归一化值（0..1）。
 *
 * <p>{@code stem} 是视觉模型从截图里抽出的题干文字（可能为空）：匹配教材时优先用它，
 * 比「第3题计算错误」这类短标签有更多可检索字面（ADR-0045 §7）。
 * {@code questionType} 是题型维度（ADR-0050 §3），旧标注为「未分类」。
 * {@code status} 是题目状态：WRONG / CORRECT / UNSURE（ADR-0052）。</p>
 */
public record LearnAnnotationView(
        UUID id,
        UUID imageId,
        double x,
        double y,
        double w,
        double h,
        String label,
        String errorType,
        String questionType,
        String status,
        String stem,
        UUID chapterId,
        String chapterPath,
        UUID knowledgePointId,
        String knowledgePointName,
        double confidence,
        String source,
        String autoStatus,
        String questionText,
        String editedQuestionText,
        String activeVersion,
        UUID mergedInto,
        Integer sortOrder,
        boolean boxEdited) {

    /** 兼容旧调用方（测试/历史代码）：无版本、未合并、无自定义排序。 */
    public LearnAnnotationView(UUID id, UUID imageId, double x, double y, double w, double h,
                               String label, String errorType, String questionType, String status,
                               String stem, UUID chapterId, String chapterPath, UUID knowledgePointId,
                               String knowledgePointName, double confidence, String source,
                               String autoStatus, String questionText) {
        this(id, imageId, x, y, w, h, label, errorType, questionType, status, stem,
                chapterId, chapterPath, knowledgePointId, knowledgePointName, confidence,
                source, autoStatus, questionText, "", "ORIGINAL", null, null, false);
    }
}
