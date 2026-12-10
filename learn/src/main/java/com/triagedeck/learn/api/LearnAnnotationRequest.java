package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LearnAnnotationRequest(
        @NotNull UUID imageId,
        @NotNull Double x,
        @NotNull Double y,
        @NotNull Double w,
        @NotNull Double h,
        @NotBlank @Size(max = 200) String label,
        @Size(max = 32) String errorType,
        UUID chapterId,
        UUID knowledgePointId) {
}
