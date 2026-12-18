package com.triagedeck.learn.api;

import jakarta.validation.constraints.Pattern;

/**
 * 结构化试卷单个内容块编辑（ADR-0089）：text 修改文字（原文保留在 originalText）、
 * inline 控制图片与相邻图片并排、move 上移/下移块、restore 还原原文/取消并排。
 */
public record LearnExamBlockUpdateRequest(
        String text,
        Boolean inline,
        @Pattern(regexp = "up|down", message = "move must be up or down") String move,
        Boolean restore) {
}
