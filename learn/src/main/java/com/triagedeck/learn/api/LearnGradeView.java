package com.triagedeck.learn.api;

import java.util.UUID;

/**
 * 孩子的一个「年级 + 学科 + 教材版本」；effective 表示当前生效的那一个。
 * {@code textbookMissing} 为 true 表示知识库里已没有对应教材（教材被删除或尚未导入），
 * 前端提示重新选择教材或删除该档案年级（ADR-0069 #48）。
 */
public record LearnGradeView(
        UUID id,
        String grade,
        String subject,
        String publisher,
        String edition,
        boolean effective,
        boolean textbookMissing) {

    public LearnGradeView(UUID id, String grade, String subject, String publisher,
                          String edition, boolean effective) {
        this(id, grade, subject, publisher, edition, effective, false);
    }
}
