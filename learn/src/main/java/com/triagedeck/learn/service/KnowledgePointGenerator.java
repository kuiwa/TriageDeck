package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.LearnTextbookImportRequest;

/**
 * 为解析得到的章节生成知识点（ADR-0045 §3）。
 *
 * <p>背景：{@code TextbookTreeBuilder} 一直返回空知识点，只有手工 JSON 导入才有，
 * 于是 docx/pdf 导入的教材在错题标注与总结里没有「知识点定位」。这里按结构生成：
 * 单元是容器不生成，课文与栏目各生成一个，名称用真实标题，描述取正文首段。</p>
 *
 * <p>生成的知识点是「位置标签」而不是教学法意义上的知识点：它保证切片有挂点、
 * 检索结果能显示到具体课文/栏目，管理员仍可在草稿里手工增补。</p>
 */
public final class KnowledgePointGenerator {

    /** 描述取正文前多少个字。 */
    static final int DESCRIPTION_CHARS = 120;
    /** 单元层不生成知识点：它下面就是课文。 */
    static final int CONTAINER_DEPTH = 1;

    private KnowledgePointGenerator() {
    }

    public static List<LearnTextbookImportRequest.Chapter> apply(
            List<LearnTextbookImportRequest.Chapter> chapters) {
        return apply(chapters, 1, new int[] {1});
    }

    private static List<LearnTextbookImportRequest.Chapter> apply(
            List<LearnTextbookImportRequest.Chapter> chapters, int depth, int[] counter) {
        if (chapters == null || chapters.isEmpty()) {
            return List.of();
        }
        List<LearnTextbookImportRequest.Chapter> result = new ArrayList<>(chapters.size());
        for (LearnTextbookImportRequest.Chapter chapter : chapters) {
            List<LearnTextbookImportRequest.Chapter> children =
                    apply(chapter.children(), depth + 1, counter);
            List<LearnTextbookImportRequest.KnowledgePoint> points =
                    chapter.knowledgePoints() == null || chapter.knowledgePoints().isEmpty()
                            ? generated(chapter, depth, counter)
                            : chapter.knowledgePoints();
            result.add(new LearnTextbookImportRequest.Chapter(
                    chapter.title(), chapter.code(), chapter.description(), chapter.content(),
                    children, points, chapter.pageFrom(), chapter.pageTo()));
        }
        return result;
    }

    private static List<LearnTextbookImportRequest.KnowledgePoint> generated(
            LearnTextbookImportRequest.Chapter chapter, int depth, int[] counter) {
        if (depth <= CONTAINER_DEPTH || chapter.title() == null || chapter.title().isBlank()) {
            return List.of();
        }
        String code = "KP-" + counter[0]++;
        return List.of(new LearnTextbookImportRequest.KnowledgePoint(
                code, truncate(chapter.title(), 200), descriptionOf(chapter)));
    }

    /** 取正文首个非空行，截断到 {@value #DESCRIPTION_CHARS} 字；描述为空时回落标题。 */
    static String descriptionOf(LearnTextbookImportRequest.Chapter chapter) {
        if (chapter.description() != null && !chapter.description().isBlank()) {
            return truncate(chapter.description().strip(), DESCRIPTION_CHARS);
        }
        String content = chapter.content();
        if (content != null && !content.isBlank()) {
            for (String line : content.split("\\R")) {
                String stripped = line.strip();
                if (!stripped.isEmpty()) {
                    return truncate(stripped, DESCRIPTION_CHARS);
                }
            }
        }
        String title = chapter.title() == null ? "" : chapter.title().strip();
        return truncate(title, DESCRIPTION_CHARS);
    }

    private static String truncate(String value, int max) {
        String stripped = value.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }
}
