package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/** 批量重新识别的逐框结果；失败项不覆盖原题目文本，由用户手动修改（ADR-0078 #149）。 */
public record LearnBoxRecognizeView(List<Item> items) {

    public record Item(UUID annotationId, boolean success, String questionText, String message) {
    }
}
