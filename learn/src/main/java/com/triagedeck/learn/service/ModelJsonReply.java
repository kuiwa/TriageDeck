package com.triagedeck.learn.service;

/** 模型回复的文本处理：兼容 Markdown 代码块包裹的 JSON。 */
final class ModelJsonReply {

    private ModelJsonReply() {
    }

    static String stripCodeFence(String value) {
        String text = value.strip();
        if (text.startsWith("```")) {
            int firstLine = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstLine > 0 && lastFence > firstLine) {
                return text.substring(firstLine + 1, lastFence).strip();
            }
        }
        return text;
    }
}
