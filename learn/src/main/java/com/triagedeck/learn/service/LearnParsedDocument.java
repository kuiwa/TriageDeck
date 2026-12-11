package com.triagedeck.learn.service;

import java.util.List;

/** 解析器统一输出：猜测的标题 + 标题块 + 面向管理员的提示。 */
public record LearnParsedDocument(
        String title,
        List<TextbookTreeBuilder.Block> blocks,
        List<String> warnings) {
}
