package com.triagedeck.learn.service;

/** 标注题目状态（ADR-0052）：WRONG=错题，CORRECT=正确题块（默认隐藏），UNSURE=待确认。 */
final class AnnotationStatuses {

    static final String WRONG = "WRONG";
    static final String CORRECT = "CORRECT";
    static final String UNSURE = "UNSURE";

    private AnnotationStatuses() {
    }

    static String normalize(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String text = value.strip().toUpperCase(java.util.Locale.ROOT);
        return switch (text) {
            case WRONG, CORRECT, UNSURE -> text;
            default -> fallback;
        };
    }
}
