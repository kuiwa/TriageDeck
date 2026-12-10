package com.triagedeck.learn.domain;

/** 上传任务状态机：PENDING → ANALYZING → ANALYZED → SUMMARIZED，任一步失败为 FAILED。 */
public enum LearnTaskStatus {
    PENDING,
    ANALYZING,
    ANALYZED,
    SUMMARIZED,
    FAILED;

    public static boolean canAnalyze(LearnTaskStatus status) {
        return status == PENDING || status == ANALYZED || status == FAILED;
    }
}
