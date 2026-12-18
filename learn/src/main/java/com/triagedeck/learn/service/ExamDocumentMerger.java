package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 跨页大题组合（ADR-0088 / 任务 167）：下一页开头没有大题标题的匿名 section 视为上一页最后一个大题
 * 的延续，把它的资料与小题合并进上一大题并记录 pageEnd；同时保留页面顺序与其余大题。
 */
final class ExamDocumentMerger {

    private ExamDocumentMerger() {
    }

    static List<ExamDocument.ExamPage> merge(List<ExamDocument.ExamPage> pages) {
        if (pages == null || pages.size() <= 1) {
            return pages == null ? List.of() : pages;
        }
        List<ExamDocument.ExamPage> result = new ArrayList<>();
        ExamDocument.ExamPage previous = null;
        for (ExamDocument.ExamPage page : pages) {
            if (previous == null) {
                result.add(page);
                previous = page;
                continue;
            }
            List<ExamDocument.ExamSection> sections = new ArrayList<>(page.sections());
            if (!sections.isEmpty()) {
                ExamDocument.ExamSection first = sections.get(0);
                ExamDocument.ExamSection prevLast = previous.sections().isEmpty()
                        ? null : previous.sections().get(previous.sections().size() - 1);
                boolean continuation = first.title() == null || first.title().isBlank();
                if (continuation && prevLast != null && "section".equals(prevLast.kind())
                        && prevLast.title() != null && !prevLast.title().isBlank()) {
                    List<ExamDocument.ExamBlock> shared = new ArrayList<>(prevLast.shared());
                    shared.addAll(first.shared());
                    List<ExamDocument.ExamQuestion> questions = new ArrayList<>(prevLast.questions());
                    questions.addAll(first.questions());
                    ExamDocument.ExamSection merged = new ExamDocument.ExamSection(
                            prevLast.id(), prevLast.title(), prevLast.kind(), prevLast.partTitle(),
                            prevLast.pageStart() == 0 ? previous.ordinal() : prevLast.pageStart(),
                            Math.max(prevLast.pageEnd(), page.ordinal()),
                            List.copyOf(shared), List.copyOf(questions));
                    List<ExamDocument.ExamSection> prevSections = new ArrayList<>(previous.sections());
                    prevSections.set(prevSections.size() - 1, merged);
                    previous = new ExamDocument.ExamPage(previous.imageId(), previous.ordinal(),
                            previous.fileName(), previous.decorations(), previous.intro(),
                            List.copyOf(prevSections));
                    result.set(result.size() - 1, previous);
                    sections.remove(0);
                }
            }
            ExamDocument.ExamPage updated = new ExamDocument.ExamPage(page.imageId(),
                    page.ordinal(), page.fileName(), page.decorations(), page.intro(),
                    List.copyOf(sections));
            result.add(updated);
            previous = updated;
        }
        return result;
    }
}
