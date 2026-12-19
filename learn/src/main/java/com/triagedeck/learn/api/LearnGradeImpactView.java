package com.triagedeck.learn.api;

/** 删除档案年级/教材前的影响统计（ADR-0099）：关联作业数与阶段汇总数。 */
public record LearnGradeImpactView(long taskCount, long reportCount) {
}
