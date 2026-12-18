package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 跨页大题组合（ADR-0088 / 任务 167、ADR-0094 / 任务 173-177）：下一页开头没有大题标题的匿名 section 视为
 * 上一页最后一个大题的延续，把它的资料与小题合并进上一大题并记录 pageEnd；下一页页首 intro 若是续写
 * （对话续行、裸题号、听力提示等）也并入上一大题资料。保留页面顺序与其余大题。
 */
final class ExamDocumentMerger {

    private static final java.util.regex.Pattern DIALOGUE = java.util.regex.Pattern.compile(
            "^\\s*[A-Za-z]\\s*[:：]");
    private static final java.util.regex.Pattern BARE_NUMBER = java.util.regex.Pattern.compile(
            "^\\s*\\d{1,3}\\s*[.、．)）]?\\s*$");
    private static final java.util.regex.Pattern LISTENING_PROMPT = java.util.regex.Pattern.compile(
            "^\\s*听.*回答第");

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
            List<ExamDocument.ExamSection> sections = new ArrayList<>(page.sections() == null
                    ? List.of() : page.sections());
            List<ExamDocument.ExamBlock> pageIntro = page.intro() == null
                    ? List.of() : page.intro();
            ExamDocument.ExamSection prevLast = previous.sections() == null || previous.sections().isEmpty()
                    ? null : previous.sections().get(previous.sections().size() - 1);
            boolean prevIsSection = prevLast != null && "section".equals(prevLast.kind())
                    && prevLast.title() != null && !prevLast.title().isBlank();
            boolean firstAnonymous = !sections.isEmpty()
                    && (sections.get(0).title() == null || sections.get(0).title().isBlank());
            boolean moveIntro = prevIsSection && !pageIntro.isEmpty()
                    && (firstAnonymous || looksLikeContinuation(pageIntro));
            boolean mergeSection = firstAnonymous && prevIsSection
                    && "section".equals(sections.get(0).kind());
            if (moveIntro || mergeSection) {
                List<ExamDocument.ExamBlock> shared = new ArrayList<>(prevLast.shared() == null
                        ? List.of() : prevLast.shared());
                if (moveIntro) {
                    shared.addAll(pageIntro);
                }
                List<ExamDocument.ExamQuestion> questions = new ArrayList<>(prevLast.questions() == null
                        ? List.of() : prevLast.questions());
                if (mergeSection) {
                    ExamDocument.ExamSection first = sections.get(0);
                    if (first.shared() != null) {
                        shared.addAll(first.shared());
                    }
                    if (first.questions() != null) {
                        questions.addAll(first.questions());
                    }
                    sections.remove(0);
                }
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
            }
            ExamDocument.ExamPage updated = new ExamDocument.ExamPage(page.imageId(),
                    page.ordinal(), page.fileName(), page.decorations(),
                    moveIntro ? List.of() : pageIntro, List.copyOf(sections));
            result.add(updated);
            if (!updated.sections().isEmpty()) {
                previous = updated;
            }
        }
        return result;
    }

    private static boolean looksLikeContinuation(List<ExamDocument.ExamBlock> intro) {
        for (ExamDocument.ExamBlock block : intro) {
            String text = block.text() == null ? "" : block.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            return DIALOGUE.matcher(text).find()
                    || BARE_NUMBER.matcher(text).matches()
                    || LISTENING_PROMPT.matcher(text).find();
        }
        return false;
    }
}
