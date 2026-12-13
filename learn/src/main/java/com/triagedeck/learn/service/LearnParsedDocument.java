package com.triagedeck.learn.service;

import java.util.List;

/**
 * 解析器统一输出：猜测的标题 + 已归一化的标题块 + 面向管理员的提示 + 归一化报告 +
 * 归一化前的标题序列。
 *
 * <p>{@code rawTitles} 只用于与校对参考 Markdown 做集合比对（ADR-0046 §2.4），
 * 不参与建库。解析器各写各的，但输出的块已经过 {@link TextbookStructureNormalizer}。</p>
 */
public record LearnParsedDocument(
        String title,
        List<TextbookTreeBuilder.Block> blocks,
        List<String> warnings,
        TextbookStructureNormalizer.Report report,
        List<String> rawTitles) {

    public LearnParsedDocument(String title, List<TextbookTreeBuilder.Block> blocks,
                               List<String> warnings, TextbookStructureNormalizer.Report report) {
        this(title, blocks, warnings, report, List.of());
    }

    public LearnParsedDocument(String title, List<TextbookTreeBuilder.Block> blocks,
                               List<String> warnings) {
        this(title, blocks, warnings, null, List.of());
    }
}
