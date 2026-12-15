package com.triagedeck.learn.service;

/** 标注题目状态（ADR-0052 / ADR-0057）：WRONG=错题，CORRECT=正确题块，UNSURE=待确认，DELETED=AI 标注被手动删除。 */
final class AnnotationStatuses {

    static final String WRONG = "WRONG";
    static final String CORRECT = "CORRECT";
    static final String UNSURE = "UNSURE";
    static final String DELETED = "DELETED";

    private AnnotationStatuses() {
    }

    static String normalize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String text = value.strip().toUpperCase(java.util.Locale.ROOT);
        return switch (text) {
            case WRONG, CORRECT, UNSURE, DELETED -> text;
            default -> fallback;
        };
    }
}
