package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 同页候选去重（ADR-0125）：OCR 题块或视觉模型可能对同一道题给出多个「题号相同、坐标不同」的候选
 * （例如分栏/重复块/相邻行误判），逐框判定后会变成多个错题标记。这里在入库前按题号 + 位置相邻合并为一条。
 */
final class QuestionCandidateDeduper {

    private static final Pattern LABEL_NUMBER = Pattern.compile(
            "第\\s*[（(]?\\s*((?:\\d+\\s*[、,，和]\\s*)*\\d+)\\s*[)）]?\\s*(?:题|空|小题)");
    private static final Pattern LEADING_NUMBER = Pattern.compile(
            "^\\s*(?:[（(]\\s*[A-Fa-f]\\s*[)）]\\s*)?(\\d{1,3})\\s*[.．、)）]");
    /** 位置相邻阈值（相对页面高度）：OCR 同一题被拆成多行时行间距通常在这个范围内。 */
    private static final double NEAR_GAP = 0.03;
    private static final double HORIZONTAL_MIN_OVERLAP = 0.3;

    private QuestionCandidateDeduper() {
    }

    static List<LearnAnalysisService.Candidate> dedupe(List<LearnAnalysisService.Candidate> items) {
        if (items == null || items.size() < 2) {
            return items == null ? List.of() : items;
        }
        List<LearnAnalysisService.Candidate> ranked = new ArrayList<>(items);
        ranked.sort(Comparator
                .comparing((LearnAnalysisService.Candidate c) -> !"WRONG".equals(c.status()))
                .thenComparing(Comparator.comparingDouble(LearnAnalysisService.Candidate::confidence).reversed())
                .thenComparingDouble(c -> c.w() * c.h()));
        List<LearnAnalysisService.Candidate> kept = new ArrayList<>();
        List<Set<Integer>> keptNumbers = new ArrayList<>();
        for (LearnAnalysisService.Candidate candidate : ranked) {
            Set<Integer> numbers = questionNumbers(candidate);
            boolean duplicate = false;
            for (int i = 0; i < kept.size(); i++) {
                if (sameQuestion(kept.get(i), keptNumbers.get(i), candidate, numbers)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                kept.add(candidate);
                keptNumbers.add(numbers);
            }
        }
        kept.sort(Comparator.comparingDouble(LearnAnalysisService.Candidate::y)
                .thenComparingDouble(LearnAnalysisService.Candidate::x));
        return kept;
    }

    /** 标签/题号优先；标签里没有题号时取题目文本第一行行首的题号。 */
    static Set<Integer> questionNumbers(LearnAnalysisService.Candidate candidate) {
        Set<Integer> numbers = new LinkedHashSet<>();
        collectLabelNumbers(candidate.label(), numbers);
        if (numbers.isEmpty()) {
            collectLeadingNumber(candidate.stem(), numbers);
        }
        if (numbers.isEmpty()) {
            collectLeadingNumber(candidate.questionText(), numbers);
        }
        return numbers;
    }

    private static void collectLabelNumbers(String label, Set<Integer> numbers) {
        if (label == null || label.isBlank()) {
            return;
        }
        Matcher matcher = LABEL_NUMBER.matcher(label);
        while (matcher.find()) {
            String group = matcher.group(1);
            for (String part : group.split("[、,，和\\s]+")) {
                if (!part.isBlank()) {
                    try {
                        numbers.add(Integer.parseInt(part.trim()));
                    } catch (NumberFormatException ignored) {
                        // 非数字忽略
                    }
                }
            }
        }
    }

    private static void collectLeadingNumber(String text, Set<Integer> numbers) {
        if (text == null || text.isBlank()) {
            return;
        }
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            Matcher matcher = LEADING_NUMBER.matcher(line);
            if (matcher.find()) {
                try {
                    numbers.add(Integer.parseInt(matcher.group(1)));
                } catch (NumberFormatException ignored) {
                    // 非数字忽略
                }
            }
            break;
        }
    }

    private static boolean sameQuestion(LearnAnalysisService.Candidate a, Set<Integer> an,
                                        LearnAnalysisService.Candidate b, Set<Integer> bn) {
        boolean near = near(a, b);
        if (!an.isEmpty() && !bn.isEmpty() && intersects(an, bn) && near) {
            return true;
        }
        boolean overlap = intersectionArea(a, b) > 0;
        if (!overlap) {
            return false;
        }
        if (!an.isEmpty() && !bn.isEmpty() && intersects(an, bn)) {
            return true;
        }
        String at = normalize(a.questionText());
        String bt = normalize(b.questionText());
        return !at.isEmpty() && at.equals(bt);
    }

    private static boolean near(LearnAnalysisService.Candidate a, LearnAnalysisService.Candidate b) {
        if (!horizontalOverlap(a, b)) {
            return false;
        }
        double aBottom = a.y() + a.h();
        double bBottom = b.y() + b.h();
        return a.y() <= bBottom + NEAR_GAP && b.y() <= aBottom + NEAR_GAP;
    }

    private static boolean horizontalOverlap(LearnAnalysisService.Candidate a, LearnAnalysisService.Candidate b) {
        double left = Math.max(a.x(), b.x());
        double right = Math.min(a.x() + a.w(), b.x() + b.w());
        double overlap = right - left;
        if (overlap <= 0) {
            return false;
        }
        double smaller = Math.min(a.w(), b.w());
        return smaller <= 0 || overlap / smaller >= HORIZONTAL_MIN_OVERLAP;
    }

    private static boolean intersects(Set<Integer> a, Set<Integer> b) {
        for (Integer value : a) {
            if (b.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private static double intersectionArea(LearnAnalysisService.Candidate a,
                                           LearnAnalysisService.Candidate b) {
        double left = Math.max(a.x(), b.x());
        double top = Math.max(a.y(), b.y());
        double right = Math.min(a.x() + a.w(), b.x() + b.w());
        double bottom = Math.min(a.y() + a.h(), b.y() + b.h());
        return Math.max(0, right - left) * Math.max(0, bottom - top);
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", "").strip();
    }
}
