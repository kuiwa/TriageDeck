package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * 英语教材的结构归一（ADR-0046 §2.3）。
 *
 * <p>MinerU 对英语教材的标题几乎不做分层：人教版七年级上册导出 27 个一级标题、
 * 499 个二级标题，其中 487 个是 {@code 1a Look at…}、{@code Listen and circle…}
 * 这类练习题。语文的「单元 / 课文 / 栏目」规则完全不匹配 {@code UNIT}，旧实现只能整体回退，
 * 于是 513 个标题全成了章节。</p>
 *
 * <p>这里只保留三类结构：{@code UNIT n}（含 {@code Starter Unit n}）、附录
 * （Listening Scripts / Grammar / Vocabulary…）、单元内的短小节标题；练习题、词表、
 * 页眉页脚一律并入正文，正文一个字都不丢。</p>
 */
final class EnglishTextbookNormalizer {

    /** {@code UNIT 1 You and Me} / {@code Starter Unit 3 Welcome!}；第三组为空表示只是「Unit 3」这种引用。 */
    private static final Pattern UNIT = Pattern.compile(
            "^(STARTER\\s+)?UNIT\\s*(\\d*)\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNIT_NUMBER = Pattern.compile(
            "^(?:STARTER\\s+)?UNIT\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern APPENDIX = Pattern.compile(
            "^(Listening Scripts|Pronunciation|Grammar|Vocabulary\\b.*|Reference Word List.*|"
                    + "Word List.*|Appendix.*|后记|附录)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern FRONT = Pattern.compile(
            "^(英语\\s*ENGLISH|七年级|致同学|CONTENTS|人民教育出版社.*)$", Pattern.CASE_INSENSITIVE);
    /** 元信息/版式标题：不是章节。 */
    private static final Pattern META = Pattern.compile(
            "^(In this unit|Section\\s|Grammar Focus|Conversation\\s+\\d|Unit\\s+\\d+$|"
                    + "By:|Dear |My dear |To my |\\d+[.、]\\s*)", Pattern.CASE_INSENSITIVE);
    /** {@code 1a}、{@code 2b}、{@code 3c} 这类练习编号。 */
    private static final Pattern NUMBERED = Pattern.compile("^\\d{1,2}\\s*[A-Za-z]");
    /** 祈使句开头的练习；不含 Interview / Start / Join 等可能是真实项目页的动词。 */
    private static final Pattern EXERCISE_START = Pattern.compile(
            "^(Listen|Read|Look|Circle|Match|Number|Tick|Fill|Complete|Repeat|Practise|Practice|"
                    + "Answer|Choose|Underline|Role-play|Discuss|Work|Write|Make|Design|Draw|Label|"
                    + "Count|Point|Say|Sing|Greet|Introduce|Describe|Retell|Translate|Order|Correct|"
                    + "Note|Add|Use|Take|Show|Turn|Watch|Play|Study|Review|Check|Test|Prepare|Plan|"
                    + "Create|Present|Report|Record|Collect|Bring|Hand|Pass|Open|Close|Clean|Sort|"
                    + "Group|Raise|Stand|Sit|Come|Go)\\b", Pattern.CASE_INSENSITIVE);
    /** {@code UNITFun Clubs5} / {@code UNIT Fun Clubs 5} → {@code UNIT 5 Fun Clubs}。 */
    private static final Pattern GARBLED_UNIT = Pattern.compile(
            "^UNIT\\s*([A-Za-z][A-Za-z’' .]*?)\\s*(\\d+)$", Pattern.CASE_INSENSITIVE);

    private static final int MAX_SECTION_CHARS = 80;
    private static final int MAX_SECTION_WORDS = 9;
    private static final int MAX_SINGLE_TOKEN_CHARS = 24;

    private EnglishTextbookNormalizer() {
    }

    /** 至少两个 {@code UNIT} 标题才认定是英语教材，避免误伤其它语种。 */
    static boolean matches(List<TextbookTreeBuilder.Block> raw) {
        int units = 0;
        for (TextbookTreeBuilder.Block block : raw) {
            if (block.level() > 0
                    && UNIT.matcher(TextbookStructureNormalizer.cleanHeading(block.title())).matches()) {
                units++;
                if (units >= 2) {
                    return true;
                }
            }
        }
        return false;
    }

    static TextbookStructureNormalizer.Result normalize(List<TextbookTreeBuilder.Block> raw,
                                                        long sourceChars) {
        List<TextbookTreeBuilder.Block> out = new ArrayList<>(raw.size());
        List<String> warnings = new ArrayList<>();
        List<Integer> unitNumbers = new ArrayList<>();
        int droppedFront = 0;
        int demotedToBody = 0;
        boolean inAppendix = false;
        boolean seenUnit = false;

        for (TextbookTreeBuilder.Block block : raw) {
            if (block.level() <= 0) {
                String text = TextbookStructureNormalizer.cleanText(block.text());
                if (!text.isEmpty()) {
                    out.add(new TextbookTreeBuilder.Block(0, null, text, block.page()));
                }
                continue;
            }
            String rawTitle = TextbookStructureNormalizer.cleanHeading(block.title());
            if (rawTitle.isEmpty()) {
                continue;
            }
            Matcher unit = UNIT.matcher(rawTitle);
            if (!inAppendix && unit.matches() && !unit.group(3).isBlank()) {
                String title = repairTitle(rawTitle);
                out.add(new TextbookTreeBuilder.Block(1, title, "", block.page()));
                seenUnit = true;
                Matcher number = UNIT_NUMBER.matcher(title);
                if (number.find()) {
                    unitNumbers.add(Integer.parseInt(number.group(1)));
                }
                continue;
            }
            if (block.level() == 1 && APPENDIX.matcher(rawTitle).matches()) {
                // 每个附录各自成根：Listening Scripts / Pronunciation / Grammar / …
                out.add(new TextbookTreeBuilder.Block(1, repairTitle(rawTitle), "", block.page()));
                inAppendix = true;
                continue;
            }
            String title = repairTitle(rawTitle);
            if (inAppendix) {
                demotedToBody++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            if (FRONT.matcher(rawTitle).matches()) {
                droppedFront++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            if (isExercise(title)) {
                demotedToBody++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            out.add(new TextbookTreeBuilder.Block(2, title, "", block.page()));
        }

        if (seenUnit) {
            warnings.add("英语教材按 UNIT / 附录重建结构；练习题、词表与页眉页脚已并入正文");
            missingUnits(unitNumbers).ifPresent(missing -> warnings.add(
                    "未识别到 UNIT " + missing + " 的标题：单元扉页可能是图片（MinerU 不输出标题），"
                            + "请重新导出或手工补充"));
        }
        if (demotedToBody > 0) {
            warnings.add("有 " + demotedToBody + " 个「标题」实际是练习题、词表或版式信息，已并入正文");
        }
        return new TextbookStructureNormalizer.Result(out,
                new TextbookStructureNormalizer.Report(0, droppedFront, 0, 0, demotedToBody,
                        sourceChars, warnings));
    }

    /** 给缺失的单元编号一个可读的缺口提示（1..最大值中没出现的编号）。 */
    private static java.util.Optional<String> missingUnits(List<Integer> numbers) {
        if (numbers.isEmpty()) {
            return java.util.Optional.empty();
        }
        int max = Collections.max(numbers);
        List<Integer> missing = IntStream.rangeClosed(1, max)
                .filter(number -> !numbers.contains(number))
                .boxed()
                .toList();
        if (missing.isEmpty()) {
            return java.util.Optional.empty();
        }
        StringJoiner joiner = new StringJoiner("、");
        missing.forEach(number -> joiner.add(String.valueOf(number)));
        return java.util.Optional.of(joiner.toString());
    }

    /** 修复 MinerU 粘连的标题：{@code UNIT1You}、{@code FavouriteSubject}、{@code UNITFun Clubs5}。 */
    static String repairTitle(String value) {
        String title = value == null ? "" : value.strip().replaceAll(" {2,}", " ");
        Matcher garbled = GARBLED_UNIT.matcher(title);
        if (garbled.matches()) {
            title = "UNIT " + garbled.group(2) + " " + garbled.group(1).strip();
        }
        title = title.replaceAll("(?<=[a-z])(?=[A-Z])", " ");
        title = title.replaceAll("(?i)\\bUNIT\\s*(\\d)", "UNIT $1");
        title = title.replaceAll("(?i)\\bUNIT (\\d)(?=[A-Za-z])", "UNIT $1 ");
        title = title.replaceAll("(?i)\\bStarter\\s*Unit\\s*(\\d)", "Starter Unit $1");
        return title.replaceAll(" {2,}", " ").strip();
    }

    /** 练习题、词表条目与版式信息：全部并入正文，正文不丢。 */
    private static boolean isExercise(String title) {
        if (META.matcher(title).find() || NUMBERED.matcher(title).find()) {
            return true;
        }
        if (title.length() > MAX_SECTION_CHARS
                || title.split("\\s+").length > MAX_SECTION_WORDS) {
            return true;
        }
        if (title.endsWith(".") || title.split("\\.").length >= 3) {
            return true;
        }
        // 单词表：asleep / astronaut / B / 32（没有空格、没有句末标点）
        if (!title.contains(" ") && title.length() <= MAX_SINGLE_TOKEN_CHARS
                && !title.matches(".*[!?].*")) {
            return true;
        }
        // 词典页被合并成一行：A asleep sleeping、B bag ball
        if (title.matches("^[A-Z](\\s+[a-z]+)+$")) {
            return true;
        }
        return EXERCISE_START.matcher(title).find();
    }
}
