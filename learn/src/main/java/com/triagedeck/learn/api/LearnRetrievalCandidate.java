package com.triagedeck.learn.api;

import java.util.UUID;

/**
 * 教材召回候选（服务内部使用，不直接对外；对外只暴露标注/总结里的章节路径）。
 * {@code pageFrom/pageTo} 只在教材来源带页码（MinerU JSON）时有值（ADR-0045 §5）。
 */
public record LearnRetrievalCandidate(
        UUID chapterId,
        String chapterPath,
        Integer pageFrom,
        Integer pageTo,
        UUID knowledgePointId,
        String knowledgePointName,
        String content,
        double score) {
}
