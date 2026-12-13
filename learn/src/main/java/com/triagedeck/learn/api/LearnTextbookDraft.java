package com.triagedeck.learn.api;

import java.util.List;

/**
 * 教材导入的草稿：解析 MinerU JSON / docx / pdf 得到，或由导出接口生成。
 *
 * <p>结构与 {@link LearnTextbookImportRequest} 一致，可直接回传给导入接口；
 * {@code warnings} 只在前端提示管理员，导入时被忽略。{@code stats} 让管理员一眼看出
 * 「多少章、多少知识点、正文覆盖率」——此前只能看到章节名，容易误以为内容被丢弃（ADR-0045 §4）。</p>
 */
public record LearnTextbookDraft(
        LearnTextbookImportRequest.Textbook textbook,
        List<LearnTextbookImportRequest.Chapter> chapters,
        List<String> warnings,
        Stats stats) {

    /** 导出接口不带统计（数据已在库里，统计对校对无意义）。 */
    public LearnTextbookDraft(LearnTextbookImportRequest.Textbook textbook,
                              List<LearnTextbookImportRequest.Chapter> chapters,
                              List<String> warnings) {
        this(textbook, chapters, warnings, null);
    }

    public record Stats(
            int chapters,
            int knowledgePoints,
            long charCount,
            long sourceChars,
            int droppedToc,
            int droppedFront,
            int droppedAuthors,
            int demoted,
            int demotedToBody) {
    }
}
