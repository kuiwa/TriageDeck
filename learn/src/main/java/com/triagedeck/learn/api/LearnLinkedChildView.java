package com.triagedeck.learn.api;

import java.util.UUID;

/** 正在使用某本教材的孩子档案（删除教材前提示确认，ADR-0069 #48）。 */
public record LearnLinkedChildView(
        UUID childId,
        String childName,
        UUID gradeId,
        String grade,
        String subject,
        String publisher,
        String edition) {
}
