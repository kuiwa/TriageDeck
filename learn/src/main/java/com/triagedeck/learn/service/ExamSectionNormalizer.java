package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.triagedeck.learn.api.ExamDocument;

/**
 * 大题保底规则（ADR-0094 / 任务 173-177）：
 * <ul>
 *   <li>每个大题（section）至少有一个题目；没有显式题目的资料型大题整道大题作为一个整题；</li>
 *   <li>大题标题和题目之前的内容作为共享上下文保留在 shared，答题只标记题目不标记上下文；</li>
 *   <li>「6. C 7. A」这类题号+答案补齐为独立小题（即使同大题已有 8. D）；</li>
 *   <li>答案行、答案表转换为题目内容后从 shared 移除，避免重复展示。</li>
 * </ul>
 */
final class ExamSectionNormalizer {

    private static final Pattern NUMBER_TOKEN = Pattern.compile("(\\d{1,3})\\s*[.．、]\\s*");
    private static final Pattern TABLE_PAIR = Pattern.compile(
            "<td[^>]*>\\s*(\\d{1,3})\\s*[.．、]?\\s*</td>\\s*<td[^>]*>([^<]*)</td>",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern ANY_NUMBER = Pattern.compile("(?<![0-9])([1-9][0-9]?)(?![0-9])");

    private ExamSectionNormalizer() {
    }

    static List<ExamDocument.ExamPage> normalize(List<ExamDocument.ExamPage> pages) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        List<ExamDocument.ExamPage> result = new ArrayList<>(pages.size());
        for (ExamDocument.ExamPage page : pages) {
            List<ExamDocument.ExamSection> sections = new ArrayList<>();
            for (ExamDocument.ExamSection section : page.sections() == null
                    ? List.<ExamDocument.ExamSection>of() : page.sections()) {
                sections.add(normalizeSection(section, page.ordinal()));
            }
            result.add(new ExamDocument.ExamPage(page.imageId(), page.ordinal(), page.fileName(),
                    page.decorations(), page.intro(), sections));
        }
        return result;
    }

    private static ExamDocument.ExamSection normalizeSection(ExamDocument.ExamSection section,
                                                             int pageOrdinal) {
        if (!"section".equals(section.kind())) {
            return section;
        }
        List<ExamDocument.ExamBlock> shared = section.shared() == null
                ? List.of() : section.shared();
        Extraction extraction = extractAnswers(shared);
        List<ExamDocument.ExamQuestion> existing = new ArrayList<>(section.questions() == null
                ? List.of() : section.questions());
        Set<String> existingNumbers = new LinkedHashSet<>();
        for (ExamDocument.ExamQuestion question : existing) {
            if (question.number() != null && !question.number().isBlank()) {
                existingNumbers.add(question.number().strip());
            }
        }
        List<ExamDocument.ExamBlock> remainingShared = new ArrayList<>();
        for (int i = 0; i < shared.size(); i++) {
            if (!extraction.usedBlockIndexes().contains(i)) {
                remainingShared.add(shared.get(i));
            }
        }
        List<ExamDocument.ExamQuestion> questions = new ArrayList<>(existing);
        double[] sharedBounds = boundsOfBlocks(shared);
        if (existing.isEmpty()) {
            ExamDocument.ExamQuestion synthesized = synthesizeWholeSection(section, extraction,
                    remainingShared, pageOrdinal, sharedBounds);
            if (synthesized != null) {
                questions.add(synthesized);
            }
        } else {
            List<ExamDocument.ExamQuestion> added = new ArrayList<>();
            for (Map.Entry<Integer, String> entry : extraction.answers().entrySet()) {
                String number = String.valueOf(entry.getKey());
                if (existingNumbers.contains(number)) {
                    continue;
                }
                double[] bounds = boundsOfAnswerBlock(extraction, shared, entry.getKey(), sharedBounds);
                added.add(answerQuestion(number, entry.getValue(), pageOrdinal, bounds));
            }
            questions.addAll(added);
            if (!added.isEmpty() && allNumeric(questions)) {
                questions.sort(Comparator.comparingInt(ExamSectionNormalizer::numberOf));
            }
        }
        return new ExamDocument.ExamSection(section.id(), section.title(), section.kind(),
                section.partTitle(), section.pageStart(), section.pageEnd(),
                List.copyOf(remainingShared), List.copyOf(questions));
    }

    private static ExamDocument.ExamQuestion synthesizeWholeSection(ExamDocument.ExamSection section,
                                                                    Extraction extraction,
                                                                    List<ExamDocument.ExamBlock> shared,
                                                                    int pageOrdinal,
                                                                    double[] fallbackBounds) {
        double[] bounds = boundsOfBlocks(shared);
        if (bounds == null) {
            bounds = fallbackBounds;
        }
        if (!extraction.answers().isEmpty()) {
            List<ExamDocument.ExamBlock> blocks = new ArrayList<>();
            for (Map.Entry<Integer, String> entry : extraction.answers().entrySet()) {
                blocks.add(textBlock(entry.getKey() + ". " + entry.getValue(), bounds));
            }
            return new ExamDocument.ExamQuestion(null,
                    rangeLabel(extraction.answers().keySet()), List.copyOf(blocks), pageOrdinal,
                    null, null);
        }
        List<Integer> sequential = sequentialNumbers(shared);
        if (sequential.size() >= 2) {
            String label = sequential.get(0) + "-" + sequential.get(sequential.size() - 1);
            return new ExamDocument.ExamQuestion(null, label,
                    List.of(textBlock("（见大题资料）", bounds)), pageOrdinal, null, null);
        }
        String title = section.title() == null ? "" : section.title().strip();
        if (shared.isEmpty() && title.isEmpty()) {
            return null;
        }
        return new ExamDocument.ExamQuestion(null, "",
                List.of(textBlock("（本大题资料题，见大题资料）", bounds)), pageOrdinal, null, null);
    }

    private static ExamDocument.ExamQuestion answerQuestion(String number, String answer,
                                                             int pageOrdinal, double[] bounds) {
        return new ExamDocument.ExamQuestion(null, number,
                List.of(textBlock(number + ". " + answer, bounds)), pageOrdinal, null, null);
    }

    /** 合成题块保留Geometry，供错题标注按几何绑定（避免结构化错题集为空）。 */
    private static ExamDocument.ExamBlock textBlock(String text, double[] bounds) {
        double x = bounds == null ? 0 : bounds[0];
        double y = bounds == null ? 0 : bounds[1];
        double w = bounds == null ? 0 : bounds[2];
        double h = bounds == null ? 0 : bounds[3];
        return new ExamDocument.ExamBlock(null, "text", "text", text, x, y, w, h, null, null, false);
    }

    private static double[] boundsOfBlocks(List<ExamDocument.ExamBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            return null;
        }
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        boolean found = false;
        for (ExamDocument.ExamBlock block : blocks) {
            if (block == null || block.w() <= 0 || block.h() <= 0) {
                continue;
            }
            minX = Math.min(minX, block.x());
            minY = Math.min(minY, block.y());
            maxX = Math.max(maxX, block.x() + block.w());
            maxY = Math.max(maxY, block.y() + block.h());
            found = true;
        }
        return found ? new double[] { minX, minY, maxX - minX, maxY - minY } : null;
    }

    private static double[] boundsOfAnswerBlock(Extraction extraction, List<ExamDocument.ExamBlock> shared,
                                                Integer number, double[] fallback) {
        Integer index = extraction.answerBlockIndexes().get(number);
        if (index != null && index >= 0 && index < shared.size()) {
            double[] bounds = boundsOfBlocks(List.of(shared.get(index)));
            if (bounds != null) {
                return bounds;
            }
        }
        return fallback;
    }

    private static String rangeLabel(Set<Integer> numbers) {
        if (numbers.isEmpty()) {
            return "";
        }
        List<Integer> sorted = new ArrayList<>(numbers);
        sorted.sort(Integer::compareTo);
        if (sorted.size() == 1) {
            return String.valueOf(sorted.get(0));
        }
        return sorted.get(0) + "-" + sorted.get(sorted.size() - 1);
    }

    private static boolean allNumeric(List<ExamDocument.ExamQuestion> questions) {
        for (ExamDocument.ExamQuestion question : questions) {
            if (numberOf(question) <= 0) {
                return false;
            }
        }
        return !questions.isEmpty();
    }

    private static int numberOf(ExamDocument.ExamQuestion question) {
        if (question.number() == null) {
            return -1;
        }
        try {
            return Integer.parseInt(question.number().replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private record Extraction(Map<Integer, String> answers, Set<Integer> usedBlockIndexes,
                              Map<Integer, Integer> answerBlockIndexes) {
    }

    private static Extraction extractAnswers(List<ExamDocument.ExamBlock> shared) {
        Map<Integer, String> answers = new LinkedHashMap<>();
        Map<Integer, Integer> answerBlockIndexes = new LinkedHashMap<>();
        Set<Integer> used = new LinkedHashSet<>();
        for (int i = 0; i < shared.size(); i++) {
            ExamDocument.ExamBlock block = shared.get(i);
            String text = block.text() == null ? "" : block.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            boolean table = "table".equals(block.kind())
                    || text.regionMatches(true, 0, "<table", 0, 6);
            Map<Integer, String> parsed = new LinkedHashMap<>();
            if (table) {
                parsed = parseTableAnswers(text);
            } else if ("shared".equals(block.kind())) {
                parsed = parseTextAnswers(text, 40);
            } else {
                parsed = parseTextAnswers(text, 20);
                if (parsed.size() < 2) {
                    parsed = parseTextAnswers(text, 12);
                    if (parsed.size() < 2) {
                        parsed.clear();
                    }
                }
            }
            if (!parsed.isEmpty()) {
                for (Map.Entry<Integer, String> entry : parsed.entrySet()) {
                    if (!answers.containsKey(entry.getKey())) {
                        answers.put(entry.getKey(), entry.getValue());
                        answerBlockIndexes.put(entry.getKey(), i);
                    }
                }
                used.add(i);
            }
        }
        return new Extraction(answers, used, answerBlockIndexes);
    }

    private static Map<Integer, String> parseTableAnswers(String html) {
        Map<Integer, String> result = new LinkedHashMap<>();
        Matcher matcher = TABLE_PAIR.matcher(html);
        while (matcher.find()) {
            int number = parseNumber(matcher.group(1));
            String answer = matcher.group(2) == null ? "" : matcher.group(2).strip();
            if (number > 0 && !answer.isEmpty() && answer.length() <= 40) {
                result.putIfAbsent(number, answer);
            }
        }
        if (result.size() >= 2) {
            return result;
        }
        String plain = HTML_TAG.matcher(html).replaceAll(" ");
        return parseTextAnswers(plain, 20);
    }

    private static Map<Integer, String> parseTextAnswers(String text, int maxAnswerLength) {
        Map<Integer, String> result = new LinkedHashMap<>();
        Matcher matcher = NUMBER_TOKEN.matcher(text);
        List<int[]> ranges = new ArrayList<>();
        List<Integer> numbers = new ArrayList<>();
        while (matcher.find()) {
            ranges.add(new int[] { matcher.start(), matcher.end() });
            numbers.add(parseNumber(matcher.group(1)));
        }
        if (numbers.isEmpty()) {
            return result;
        }
        for (int i = 0; i < ranges.size(); i++) {
            int answerStart = ranges.get(i)[1];
            int answerEnd = i + 1 < ranges.size() ? ranges.get(i + 1)[0] : text.length();
            if (answerEnd < answerStart) {
                continue;
            }
            String answer = text.substring(answerStart, answerEnd).strip();
            answer = answer.replaceAll("^[\\s:：]+", "").strip();
            if (numbers.get(i) <= 0 || answer.isEmpty() || answer.length() > maxAnswerLength) {
                continue;
            }
            if (answer.contains("（见") || answer.contains("__")) {
                continue;
            }
            result.putIfAbsent(numbers.get(i), answer);
        }
        return result;
    }

    private static int parseNumber(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static List<Integer> sequentialNumbers(List<ExamDocument.ExamBlock> shared) {
        List<Integer> candidates = new ArrayList<>();
        for (ExamDocument.ExamBlock block : shared) {
            String text = block.text() == null ? "" : block.text();
            if (text.regionMatches(true, 0, "<table", 0, 6)) {
                text = HTML_TAG.matcher(text).replaceAll(" ");
            }
            Matcher matcher = ANY_NUMBER.matcher(text);
            while (matcher.find()) {
                int value = parseNumber(matcher.group(1));
                if (value > 0 && value <= 150) {
                    candidates.add(value);
                }
            }
        }
        List<Integer> best = new ArrayList<>();
        List<Integer> run = new ArrayList<>();
        for (Integer value : candidates) {
            if (run.isEmpty() || value == run.get(run.size() - 1) + 1) {
                run.add(value);
            } else if (value.equals(run.get(run.size() - 1))) {
                continue;
            } else {
                if (run.size() > best.size()) {
                    best = new ArrayList<>(run);
                }
                run = new ArrayList<>();
                run.add(value);
            }
        }
        if (run.size() > best.size()) {
            best = run;
        }
        return best.size() >= 3 ? best : List.of();
    }
}
