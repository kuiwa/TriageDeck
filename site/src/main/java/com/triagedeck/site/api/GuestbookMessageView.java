package com.triagedeck.site.api;

import java.time.Instant;
import java.util.UUID;

public record GuestbookMessageView(
        UUID id,
        String author,
        String content,
        Instant createdAt) {
}
