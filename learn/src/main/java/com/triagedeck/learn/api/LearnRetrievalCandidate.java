package com.triagedeck.learn.api;

import java.util.UUID;

/** 教材召回候选（服务内部使用，不直接对外；对外只暴露标注/总结里的章节路径）。 */
public record LearnRetrievalCandidate(
        UUID chapterId,
        String chapterPath,
        UUID knowledgePointId,
        String knowledgePointName,
        String content,
        double score) {
}
