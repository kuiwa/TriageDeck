package com.triagedeck.learn.api;

import java.util.UUID;

/** 孩子的一个「年级 + 学科 + 教材版本」；effective 表示当前生效的那一个。 */
public record LearnGradeView(
        UUID id,
        String grade,
        String subject,
        String publisher,
        String edition,
        boolean effective) {
}
