package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** 识别前拖动图片页码排序（ADR-0093 / 任务 172）：按数组顺序重写页序，识别按页序执行。 */
public record LearnImageOrderRequest(
        @NotNull List<@NotNull UUID> imageIds) {
}
