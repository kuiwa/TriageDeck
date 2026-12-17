package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/**
 * 章节视图。
 *
 * <p>{@code charCount} / {@code preview} 让前端能看到「正文确实入库了」——此前只有章节名，
 * 用户会以为解析把内容丢了（ADR-0045 §4）。{@code pageFrom/pageTo} 只在来源带页码时有值。</p>
 */
public record LearnChapterView(
        UUID id,
        UUID parentId,
        int ordinal,
        String title,
        String path,
        int charCount,
        String preview,
        String content,
        Integer pageFrom,
        Integer pageTo,
        List<LearnKnowledgePointView> knowledgePoints) {
}
