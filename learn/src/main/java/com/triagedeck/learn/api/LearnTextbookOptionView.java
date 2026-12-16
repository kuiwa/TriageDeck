package com.triagedeck.learn.api;

import java.util.UUID;

/**
 * 孩子档案选择年级/教材用的最小教材选项（ADR-0069 #118）：
 * 普通用户看不到教材知识库，但添加/修改档案年级仍需要可选教材的学科/年级/出版社/版本。
 */
public record LearnTextbookOptionView(
        UUID id,
        String subject,
        String grade,
        String publisher,
        String edition,
        String title) {
}
