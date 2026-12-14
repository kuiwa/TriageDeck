package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 标注请求：{@code stem}（题干）可选，手工标注可以不填；模型标注会自动带上（ADR-0045 §7）。
 * {@code questionType} 可选，空值归为「未分类」（ADR-0050 §3）。
 */
public record LearnAnnotationRequest(
        @NotNull UUID imageId,
        @NotNull Double x,
        @NotNull Double y,
        @NotNull Double w,
        @NotNull Double h,
        @NotBlank @Size(max = 200) String label,
        @Size(max = 32) String errorType,
        @Size(max = 32) String questionType,
        @Size(max = 16) String status,
        @Size(max = 500) String stem,
        UUID chapterId,
        UUID knowledgePointId) {
}
