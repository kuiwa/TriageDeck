package com.triagedeck.learn.api;

import java.util.UUID;

public record LearnImageView(
        UUID id,
        int ordinal,
        String fileName,
        String contentType,
        long byteSize,
        boolean analyzed) {
}
