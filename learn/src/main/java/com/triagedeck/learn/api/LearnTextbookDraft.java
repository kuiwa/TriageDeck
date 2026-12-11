package com.triagedeck.learn.api;

import java.util.List;

/**
 * 教材导入的草稿：解析 docx/pdf 得到，或由导出接口生成。
 *
 * <p>结构与 {@link LearnTextbookImportRequest} 一致，可直接回传给导入接口；
 * {@code warnings} 只在前端提示管理员，导入时被忽略。</p>
 */
public record LearnTextbookDraft(
        LearnTextbookImportRequest.Textbook textbook,
        List<LearnTextbookImportRequest.Chapter> chapters,
        List<String> warnings) {
}
