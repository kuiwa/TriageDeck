package com.triagedeck.learn.api;

import jakarta.validation.constraints.Size;

/**
 * 题目文本编辑/版本切换（ADR-0074 #142）。
 * {@code questionText} 写入修改版本；{@code activeVersion} 在 ORIGINAL / EDITED 之间切换。
 */
public record LearnQuestionEditRequest(
        @Size(max = 20000) String questionText,
        @Size(max = 16) String activeVersion) {
}
