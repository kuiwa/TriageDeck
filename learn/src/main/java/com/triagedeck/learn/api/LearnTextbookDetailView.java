package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

public record LearnTextbookDetailView(
        UUID id,
        String subject,
        String grade,
        String publisher,
        String edition,
        String title,
        String source,
        List<LearnChapterView> chapters) {
}
