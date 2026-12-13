package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Heading;
import org.commonmark.node.Text;
import org.commonmark.parser.Parser;

/**
 * Markdown 参考文件的标题抽取与集合比对（ADR-0045 §1、ADR-0046 §2.4）。
 *
 * <p>MinerU 的 Markdown 只用于人工校对，<b>从不参与建库</b>。它能回答的问题只有一个：
 * 「这份 MD 与 JSON 是不是同一次导出、JSON 遍历有没有漏块」。因此比对改成
 * <b>归一化后的多重集比对</b>，不再按位置逐项比：封面、目录、作者行在两边同在，
 * 按位置比会因为草稿剔除了它们而永远从第 1 个标题就报错。</p>
 */
public final class MarkdownReferenceExtractor {

    /** 差异示例最多列几个，避免 warning 变成几百行。 */
    private static final int MAX_EXAMPLES = 5;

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
     * 归一化多重集比对：报告只在 MD 出现、只在 JSON 出现的标题（各最多 5 个）。
     * 参考文件为空时给一条提示；两边一致时返回空列表。
     */
    public static List<String> compare(List<String> fromJson, List<String> fromMarkdown) {
        List<String> json = fromJson == null ? List.of() : fromJson;
        List<String> markdown = fromMarkdown == null ? List.of() : fromMarkdown;
        if (markdown.isEmpty()) {
            return List.of("参考 Markdown 里没有标题，无法用于校对；已按 JSON 结果生成草稿");
        }
        Map<String, Integer> jsonCounts = counts(json);
        Map<String, Integer> markdownCounts = counts(markdown);
        Set<String> onlyInMarkdown = difference(markdownCounts, jsonCounts);
        Set<String> onlyInJson = difference(jsonCounts, markdownCounts);
        if (onlyInMarkdown.isEmpty() && onlyInJson.isEmpty()) {
            return List.of();
        }
        StringBuilder warning = new StringBuilder();
        warning.append("参考 Markdown 与 JSON 的标题不一致：JSON ").append(json.size())
                .append(" 个、Markdown ").append(markdown.size())
                .append(" 个；这通常说明两份文件不是同一次 MinerU 导出，或 JSON 里有块没被读到");
        if (!onlyInMarkdown.isEmpty()) {
            warning.append("。只在 Markdown 出现：").append(examples(onlyInMarkdown, display(markdown)));
        }
        if (!onlyInJson.isEmpty()) {
            warning.append("。只在 JSON 出现：").append(examples(onlyInJson, display(json)));
        }
        return List.of(warning.toString());
    }

    /** 文本归一：去 HTML、去所有空白、统一小写；标题层级与空格差异不算差异。 */
    static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("<[^>]+>", "")
                .replaceAll("\\s+", "")
                .toLowerCase(Locale.ROOT);
    }

    private static Map<String, Integer> counts(List<String> titles) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String title : titles) {
            String key = normalize(title);
            if (!key.isEmpty()) {
                counts.merge(key, 1, Integer::sum);
            }
        }
        return counts;
    }

    /** {@code left} 中出现次数多于 {@code right} 的标题（按首次出现顺序）。 */
    private static Set<String> difference(Map<String, Integer> left, Map<String, Integer> right) {
        Set<String> result = new LinkedHashSet<>();
        for (Map.Entry<String, Integer> entry : left.entrySet()) {
            if (entry.getValue() > right.getOrDefault(entry.getKey(), 0)) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    /** 归一化键 → 首次出现的原始标题，warning 里展示原文而不是去空格的键。 */
    private static Map<String, String> display(List<String> titles) {
        Map<String, String> display = new LinkedHashMap<>();
        for (String title : titles) {
            String key = normalize(title);
            if (!key.isEmpty()) {
                display.putIfAbsent(key, title);
            }
        }
        return display;
    }

    private static String examples(Set<String> titles, Map<String, String> display) {
        StringJoiner joiner = new StringJoiner("、");
        int count = 0;
        for (String title : titles) {
            if (count++ >= MAX_EXAMPLES) {
                joiner.add("…（共 " + titles.size() + " 个）");
                break;
            }
            joiner.add(abbreviate(display.getOrDefault(title, title)));
        }
        return joiner.toString();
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

    private static String abbreviate(String value) {
        String text = value == null ? "" : value.strip();
        return text.length() <= 40 ? text : text.substring(0, 40) + "…";
    }
}
