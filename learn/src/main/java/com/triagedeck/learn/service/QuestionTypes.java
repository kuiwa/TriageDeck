package com.triagedeck.learn.service;

import java.util.List;
import java.util.Set;

/** 题型字典（ADR-0050 §3）：与 V8 的 ck_learn_annotation_question_type 保持一致。 */
final class QuestionTypes {

    static final String UNKNOWN = "未分类";
    static final String OTHER = "其他";
    static final Set<String> ALLOWED = Set.of(
            "选择", "填空", "计算", "解答", "阅读", "写作", "听力", "实验", "其他", "未分类");
    static final List<String> OPTIONS = List.of(
            "选择", "填空", "计算", "解答", "阅读", "写作", "听力", "实验", "其他", "未分类");

    private QuestionTypes() {
    }

    /** 空值/未给出 → 未分类；无法识别 → 其他（与模型无关的人为输入不丢，但归档到其他）。 */
    static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        String text = value.strip();
        if (ALLOWED.contains(text)) {
            return text;
        }
        return OTHER;
    }
}
