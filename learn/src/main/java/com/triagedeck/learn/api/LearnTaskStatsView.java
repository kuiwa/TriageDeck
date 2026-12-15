package com.triagedeck.learn.api;

/**
 * 任务识别统计（ADR-0053 #78 / ADR-0054 #78）：用于追踪自动识别与人工修正效果。
 * {@code markRate} = 自动标记且仍为错题 / 当前错题总数；
 * {@code falsePositiveRate} = 被自动标错后人工改回正确 / 当前错题总数；
 * {@code ocrMarkerCount/ocrBlockCount/ocrGroupCount/candidateCount/droppedCount} 来自每图诊断快照，
 * {@code missedRate = droppedCount / (ocrGroupCount + droppedCount)} 用来判断数量不对是 OCR 丢块还是后续环节丢弃。
 */
public record LearnTaskStatsView(
        int total,
        int wrong,
        int correct,
        int autoWrong,
        int manualWrong,
        int falsePositive,
        double markRate,
        double falsePositiveRate,
        double avgConfidence,
        int ocrMarkerCount,
        int ocrBlockCount,
        int ocrGroupCount,
        int candidateCount,
        int droppedCount,
        double missedRate) {
}
