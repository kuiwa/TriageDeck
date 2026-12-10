package com.triagedeck.learn.api;

import java.util.UUID;

public record LearnTextbookView(
        UUID id,
        String subject,
        String grade,
        String publisher,
        String edition,
        String title,
        String source,
        int chapterCount,
        int knowledgePointCount,
        int chunkCount) {
}
