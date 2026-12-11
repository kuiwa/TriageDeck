package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnTextbookImportRequest;

/**
 * 把「带层级的标题块」组装成导入用的章节树，以及把数据库里的扁平行还原成同一棵树。
 *
 * <p>两个方向共用同一份结构约定（{@link LearnTextbookImportRequest.Chapter}），
 * 这样「导出 → 修改 → 回传」是真正的往返，不需要人工转换格式。</p>
 */
public final class TextbookTreeBuilder {

    /** 单章正文上限，与 {@code LearnTextbookImportRequest.Chapter#content} 的校验一致（契约 §1.6）。 */
    public static final int MAX_CONTENT_CHARS = 20000;

    private TextbookTreeBuilder() {
    }

    /** 解析器产出的标题块：{@code level} 1..6 为标题，0 为正文。 */
    public record Block(int level, String title, String text) {
    }

    private static final class Node {
        final int level;
        final String title;
        final StringBuilder text = new StringBuilder();
        final List<Node> children = new ArrayList<>();

        Node(int level, String title) {
            this.level = level;
            this.title = title;
        }
    }

    /** 按层级堆栈组装章节树；没有标题时返回单个「全文」章节。 */
    public static List<LearnTextbookImportRequest.Chapter> build(List<Block> blocks) {
        List<Node> roots = new ArrayList<>();
        List<Node> stack = new ArrayList<>();
        StringBuilder loose = new StringBuilder();

        for (Block block : blocks) {
            if (block.level() <= 0 || block.title() == null || block.title().isBlank()) {
                String text = block.text() == null ? "" : block.text().strip();
                if (text.isEmpty()) {
                    continue;
                }
                if (stack.isEmpty()) {
                    if (!loose.isEmpty()) {
                        loose.append('\n');
                    }
                    loose.append(text);
                } else {
                    Node current = stack.get(stack.size() - 1);
                    if (!current.text.isEmpty()) {
                        current.text.append('\n');
                    }
                    current.text.append(text);
                }
                continue;
            }
            Node node = new Node(block.level(), block.title().strip());
            while (!stack.isEmpty() && stack.get(stack.size() - 1).level >= node.level) {
                stack.remove(stack.size() - 1);
            }
            if (stack.isEmpty()) {
                roots.add(node);
            } else {
                stack.get(stack.size() - 1).children.add(node);
            }
            stack.add(node);
        }

        if (roots.isEmpty()) {
            if (loose.isEmpty()) {
                return List.of();
            }
            return List.of(new LearnTextbookImportRequest.Chapter(
                    "全文", "", "", loose.toString(), List.of(), List.of()));
        }
        List<LearnTextbookImportRequest.Chapter> chapters = new ArrayList<>(roots.size());
        for (Node root : roots) {
            chapters.add(toChapter(root));
        }
        return chapters;
    }

    private static LearnTextbookImportRequest.Chapter toChapter(Node node) {
        List<LearnTextbookImportRequest.Chapter> children = new ArrayList<>();
        List<String> pieces = split(node.text.toString().strip(), MAX_CONTENT_CHARS);
        for (int i = 1; i < pieces.size(); i++) {
            children.add(new LearnTextbookImportRequest.Chapter(
                    node.title + "（续 " + (i + 1) + "）", "", "", pieces.get(i), List.of(), List.of()));
        }
        for (Node child : node.children) {
            children.add(toChapter(child));
        }
        String content = pieces.isEmpty() ? "" : pieces.get(0);
        return new LearnTextbookImportRequest.Chapter(
                node.title, "", "", content, children, List.of());
    }

    /**
     * 把数据库里的扁平章节还原成导入结构：{@code contentByChapter} 是该章节的切片拼接结果。
     * 超长正文同样拆成「（续 N）」子章，保证回传时满足 content 长度限制。
     */
    public static List<LearnTextbookImportRequest.Chapter> nest(List<LearnChapterView> flat,
                                                                Map<UUID, String> contentByChapter) {
        Map<UUID, List<LearnChapterView>> byParent = new LinkedHashMap<>();
        for (LearnChapterView chapter : flat) {
            byParent.computeIfAbsent(chapter.parentId(), key -> new ArrayList<>()).add(chapter);
        }
        for (List<LearnChapterView> siblings : byParent.values()) {
            siblings.sort(Comparator.comparingInt(LearnChapterView::ordinal));
        }
        return nestLevel(byParent, contentByChapter, null);
    }

    private static List<LearnTextbookImportRequest.Chapter> nestLevel(
            Map<UUID, List<LearnChapterView>> byParent,
            Map<UUID, String> contentByChapter,
            UUID parentId) {
        List<LearnChapterView> siblings = byParent.getOrDefault(parentId, List.of());
        List<LearnTextbookImportRequest.Chapter> result = new ArrayList<>(siblings.size());
        for (LearnChapterView chapter : siblings) {
            List<LearnTextbookImportRequest.Chapter> children =
                    new ArrayList<>(nestLevel(byParent, contentByChapter, chapter.id()));
            List<String> pieces = split(contentByChapter.getOrDefault(chapter.id(), ""), MAX_CONTENT_CHARS);
            for (int i = 1; i < pieces.size(); i++) {
                children.add(0, new LearnTextbookImportRequest.Chapter(
                        chapter.title() + "（续 " + (i + 1) + "）", "", "", pieces.get(i), List.of(), List.of()));
            }
            List<LearnTextbookImportRequest.KnowledgePoint> points = chapter.knowledgePoints().stream()
                    .map(point -> new LearnTextbookImportRequest.KnowledgePoint(
                            point.code(), point.name(), point.description()))
                    .toList();
            result.add(new LearnTextbookImportRequest.Chapter(
                    chapter.title(), "", "",
                    pieces.isEmpty() ? "" : pieces.get(0),
                    children, points));
        }
        return result;
    }

    /** 按段落边界切分，单片不超过 {@code max} 字。 */
    public static List<String> split(String text, int max) {
        List<String> pieces = new ArrayList<>();
        String remaining = text == null ? "" : text.strip();
        if (remaining.isEmpty()) {
            return pieces;
        }
        while (remaining.length() > max) {
            int cut = remaining.lastIndexOf('\n', max);
            if (cut <= 0) {
                cut = max;
            }
            pieces.add(remaining.substring(0, cut).strip());
            remaining = remaining.substring(cut).strip();
        }
        if (!remaining.isEmpty()) {
            pieces.add(remaining);
        }
        return pieces;
    }
}
