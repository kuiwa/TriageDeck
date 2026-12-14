package com.triagedeck.learn.service;

/** 错因字典归一：模型/人工传入的任意字符串都收敛到五个可选值。 */
final class AnnotationErrorTypes {

    static final String OTHER = "其他";

    private AnnotationErrorTypes() {
    }

    static String normalize(String value) {
        String v = value == null ? "" : value.strip();
        return switch (v) {
            case "计算错误", "概念错误", "审题错误", "书写错误", OTHER -> v;
            default -> OTHER;
        };
    }
}
