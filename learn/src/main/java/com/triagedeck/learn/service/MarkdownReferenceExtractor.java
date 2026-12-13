package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;

import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Heading;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;

/**
 * Markdown 参考文件的标题抽取（ADR-0045 §1）。
 *
 * <p>MinerU 的 Markdown 只用于人工校对：前端按原样预览，后端只取标题序列与 JSON 结果比对，
 * 不一致时给 warning 提示管理员核对层级。<b>从不参与建库</b>——两份正文同时入库会在召回里
 * 互相竞争，还需要脆弱的块级对齐。</p>
 */
public final class MarkdownReferenceExtractor {

    private MarkdownReferenceExtractor() {
    }

    /** 按文档顺序返回标题文本（忽略层级）。 */
    public static List<String> headings(String markdown) {
        if (markdown == null || markdown.isBlank()) {
            return List.of();
        }
        Parser parser = Parser.builder().build();
        List<String> titles = new ArrayList<>();
        parser.parse(markdown).accept(new AbstractVisitor() {
            @Override
            public void visit(Heading heading) {
                String text = textOf(heading);
                if (!text.isBlank()) {
                    titles.add(text.strip());
                }
                visitChildren(heading);
            }
        });
        return titles;
    }

    /**
     * 比对两边的标题序列：只报告数量与首个差异，不尝试修复。
     * 参考文件解析失败时返回一条提示，不阻断任务。
     */
    public static List<String> compare(List<String> fromJson, List<String> fromMarkdown) {
        if (fromMarkdown.isEmpty()) {
            return List.of("参考 Markdown 里没有标题，无法用于校对；已按 JSON 结果生成草稿");
        }
        List<String> warnings = new ArrayList<>();
        int jsonCount = fromJson.size();
        int mdCount = fromMarkdown.size();
        if (jsonCount != mdCount) {
            warnings.add("参考 Markdown 有 " + mdCount + " 个标题，JSON 识别出 " + jsonCount
                    + " 个，两者不一致；请以 JSON 草稿为准并核对章节树");
        }
        int limit = Math.min(jsonCount, mdCount);
        for (int i = 0; i < limit; i++) {
            String left = normalize(fromJson.get(i));
            String right = normalize(fromMarkdown.get(i));
            if (!left.equals(right)) {
                warnings.add("第 " + (i + 1) + " 个标题不一致：JSON「" + abbreviate(fromJson.get(i))
                        + "」/ Markdown「" + abbreviate(fromMarkdown.get(i)) + "」");
                break;
            }
        }
        return warnings;
    }

    private static String textOf(Heading heading) {
        StringBuilder sb = new StringBuilder();
        heading.accept(new AbstractVisitor() {
            @Override
            public void visit(Text text) {
                sb.append(text.getLiteral());
            }
        });
        return sb.toString();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "").strip();
    }

    private static String abbreviate(String value) {
        String text = value == null ? "" : value.strip();
        return text.length() <= 40 ? text : text.substring(0, 40) + "…";
    }
}
