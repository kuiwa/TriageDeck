package com.triagedeck.learn.api;

/**
 * 任务识别统计（ADR-0053 #78）：用于追踪自动识别与人工修正效果。
 * {@code markRate} = 自动标记且仍为错题 / 当前错题总数；
 * {@code falsePositiveRate} = 被自动标错后人工改回正确 / 当前错题总数。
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
        double avgConfidence) {
}
