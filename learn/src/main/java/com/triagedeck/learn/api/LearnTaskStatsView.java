package com.triagedeck.learn.api;

/**
 * 任务识别统计（ADR-0056 #90）：按人工最终结果作为真值，
 * {@code auto_status} 保留模型原始判定。
 * TP = 自动判错且最终仍错；FN = 最终错但不是自动判错；FP = 自动判错但最终正确；
 * Total = TP + FN；Recall = TP/(TP+FN)；Precision = TP/(TP+FP)；Accuracy = TP/Total。
 */
public record LearnTaskStatsView(
        int tp,
        int fn,
        int fp,
        int total,
        double recall,
        double precision,
        double accuracy) {
}
