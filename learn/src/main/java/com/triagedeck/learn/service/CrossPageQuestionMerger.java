package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 跨页题目拼接（ADR-0074 #134）：前页最后一题只到 A/B 选项、后页开头续接 C/D 选项时，
 * 按页码顺序合并为一道题。仅用于整任务识别，单页识别不跨页。
 */
final class CrossPageQuestionMerger {

    private static final Pattern QUESTION_START = Pattern.compile(
            "^\\s*(?:(?:[（(]\\s*[A-Fa-f]\\s*[)）]\\s*)|(?:[A-Fa-f]\\s*(?=\\d)))?"
                    + "(\\d+\\s*[.、．)）]|[（(]\\s*\\d+\\s*[)）]|[一二三四五六七八九十]+\\s*[、.．])");
    private static final Pattern OPTION_LINE = Pattern.compile(
            "^\\s*([A-F])\\s*[.．、:：)）]");
    private static final Pattern OPTION_MARK = Pattern.compile(
            "(?:^|\\s)([A-F])\\s*[.．、:：)）]");

    private CrossPageQuestionMerger() {
    }

    static List<List<LearnAnalysisService.Candidate>> merge(
            List<List<LearnAnalysisService.Candidate>> pages) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        List<List<LearnAnalysisService.Candidate>> result = new ArrayList<>(pages.size());
        for (List<LearnAnalysisService.Candidate> page : pages) {
            result.add(page == null ? new ArrayList<>() : new ArrayList<>(page));
        }
        for (int i = 0; i < result.size() - 1; i++) {
            List<LearnAnalysisService.Candidate> prev = result.get(i);
            if (prev.isEmpty()) {
                continue;
            }
            int nextIndex = i + 1;
            while (nextIndex < result.size() && result.get(nextIndex).isEmpty()) {
                nextIndex++;
            }
            if (nextIndex >= result.size()) {
                break;
            }
            List<LearnAnalysisService.Candidate> next = result.get(nextIndex);
            LearnAnalysisService.Candidate tail = prev.get(prev.size() - 1);
            LearnAnalysisService.Candidate head = next.get(0);
            if (!canMerge(tail, head)) {
                continue;
            }
            prev.set(prev.size() - 1, combine(tail, head));
            next.remove(0);
        }
        return result;
    }

    static boolean canMerge(LearnAnalysisService.Candidate prev,
                            LearnAnalysisService.Candidate next) {
        String nextText = next.questionText() == null ? "" : next.questionText().strip();
        String firstLine = firstNonBlankLine(nextText);
        if (firstLine.isEmpty() || QUESTION_START.matcher(firstLine).find()) {
            return false;
        }
        Matcher option = OPTION_LINE.matcher(firstLine);
        if (!option.find()) {
            return false;
        }
        int nextLetter = option.group(1).charAt(0) - 'A' + 1;
        int prevMax = maxOptionLetter(prev.questionText());
        if (prevMax == 0) {
            return nextLetter == 1;
        }
        return nextLetter > prevMax;
    }

    private static LearnAnalysisService.Candidate combine(
            LearnAnalysisService.Candidate tail, LearnAnalysisService.Candidate head) {
        String prevText = tail.questionText() == null ? "" : tail.questionText();
        String nextText = head.questionText() == null ? "" : head.questionText();
        String mergedText = prevText.isBlank() ? nextText : prevText + "\n" + nextText;
        boolean tailWrong = "WRONG".equals(tail.status());
        boolean headWrong = "WRONG".equals(head.status());
        String status = tailWrong || headWrong ? "WRONG" : tail.status();
        String label = tailWrong || !headWrong ? tail.label() : head.label();
        String errorType = tailWrong || !headWrong ? tail.errorType() : head.errorType();
        String questionType = tail.questionType() != null && !QuestionTypes.UNKNOWN.equals(tail.questionType())
                ? tail.questionType() : head.questionType();
        String stem = tail.stem() != null && !tail.stem().isBlank() ? tail.stem() : head.stem();
        return new LearnAnalysisService.Candidate(tail.x(), tail.y(), tail.w(), tail.h(),
                label, errorType, questionType, status, stem, truncate(mergedText, 20000),
                Math.max(tail.confidence(), head.confidence()));
    }

    private static String firstNonBlankLine(String text) {
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) {
                return line.strip();
            }
        }
        return "";
    }

    private static int maxOptionLetter(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        Matcher matcher = OPTION_MARK.matcher(text);
        int max = 0;
        while (matcher.find()) {
            max = Math.max(max, matcher.group(1).charAt(0) - 'A' + 1);
        }
        return max;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
