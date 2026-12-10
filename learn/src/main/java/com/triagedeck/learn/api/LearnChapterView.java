package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

public record LearnChapterView(
        UUID id,
        UUID parentId,
        int ordinal,
        String title,
        String path,
        List<LearnKnowledgePointView> knowledgePoints) {
}
