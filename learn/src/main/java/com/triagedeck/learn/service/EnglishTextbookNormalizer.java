package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * 英语教材的结构归一（ADR-0046 §2.3、ADR-0047）。
 *
 * <p>MinerU 对英语教材的标题几乎不做分层：人教版七年级上册导出 27 个一级标题、
 * 499 个二级标题，其中 487 个是 {@code 1a Look at…}、{@code Listen and circle…}
 * 这类练习题。语文的「单元 / 课文 / 栏目」规则完全不匹配 {@code UNIT}，旧实现只能整体回退，
 * 于是 513 个标题全成了章节。</p>
 *
 * <p>这里只保留三类结构：{@code UNIT n}（含 {@code Starter Unit n}）、附录
 * （Listening Scripts / Grammar / Vocabulary…）、单元内的短小节标题；练习题、词表、
 * 页眉页脚一律并入正文，正文一个字都不丢。</p>
 *
 * <p>单元扉页的序号常是美术字（MinerU 只认得出 {@code We're Family!}，认不出 {@code UNIT 2}），
 * 所以单元边界按扉页上的 {@code In this unit, you will} 定位，缺失的编号按前后顺序补
 * （ADR-0047）。</p>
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
    /**
     * 单元扉页的固定文字：每个单元第一页都印着 {@code In this unit, you will…}。
     * 扉页上的序号常常是美术字（MinerU 识别不出），但这行小字一定在，用它定位单元边界。
     */
    private static final Pattern COVER_MARKER = Pattern.compile(
            "In this unit, you will", Pattern.CASE_INSENSITIVE);
    /** 扉页上的版式标题，不是单元名。 */
    private static final Pattern COVER_NOISE = Pattern.compile(
            "^(In this unit.*|Look and share|BIG Question|SECTION [AB]|Section [AB]|Unit \\d+)$",
            Pattern.CASE_INSENSITIVE);
    /** 被版面截断的句子：{@code Email Bill at}（下半句在下一页）。 */
    private static final Pattern FRAGMENT_TAIL = Pattern.compile(
            "\\b(at|in|on|to|for|with|from|about|of|by)$", Pattern.CASE_INSENSITIVE);
    /** 人名牌 / 卡片标签的形状：2–3 个首字母大写的词。 */
    private static final Pattern NAME_SHAPE = Pattern.compile(
            "^\\p{Lu}[\\p{L}'’]* \\p{Lu}[\\p{L}'’]*( \\p{Lu}[\\p{L}'’]*)?$");

    private static final int MAX_COVER_TITLE_CHARS = 60;
    private static final int MAX_COVER_TITLE_WORDS = 8;

    private static final int MAX_SECTION_CHARS = 80;
    private static final int MAX_SECTION_WORDS = 9;
    private static final int MAX_SINGLE_TOKEN_CHARS = 24;

    private EnglishTextbookNormalizer() {
    }

    /** 至少两个 UNIT 标题（或两张单元扉页）才认定是英语教材，避免误伤其它语种。 */
    static boolean matches(List<TextbookTreeBuilder.Block> raw) {
        int units = coverTitles(raw).size();
        for (TextbookTreeBuilder.Block block : raw) {
            if (block.level() > 0
                    && UNIT.matcher(TextbookStructureNormalizer.cleanHeading(block.title())).matches()) {
                units++;
            }
        }
        return units >= 2;
    }

    static TextbookStructureNormalizer.Result normalize(List<TextbookTreeBuilder.Block> raw,
                                                        long sourceChars) {
        List<TextbookTreeBuilder.Block> out = new ArrayList<>(raw.size());
        List<String> warnings = new ArrayList<>();
        List<Integer> unitNumbers = new ArrayList<>();
        Map<Integer, Integer> unitPages = new HashMap<>();
        List<String> inferredNumbers = new ArrayList<>();
        int droppedFront = 0;
        int demotedToBody = 0;
        boolean inAppendix = false;
        boolean seenUnit = false;
        Map<Integer, String> pageBody = null;

        Map<Integer, Integer> coverTitles = coverTitles(raw);
        Map<Integer, Integer> coverNumbers = numberCovers(raw, coverTitles, inferredNumbers);

        for (int index = 0; index < raw.size(); index++) {
            TextbookTreeBuilder.Block block = raw.get(index);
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
            Integer coverNumber = coverNumbers.get(index);
            if (coverNumber != null) {
                String title = unitTitle(coverNumber, rawTitle);
                out.add(new TextbookTreeBuilder.Block(1, title, "", block.page()));
                seenUnit = true;
                unitNumbers.add(coverNumber);
                if (block.page() > 0) {
                    unitPages.put(coverNumber, block.page());
                }
                continue;
            }
            if (block.page() > 0 && coverTitles.containsKey(block.page())) {
                // 扉页上的大问题 / In this unit, you will / Look and share 都是封面信息
                demotedToBody++;
                out.add(new TextbookTreeBuilder.Block(0, null, rawTitle, block.page()));
                continue;
            }
            Matcher unit = UNIT.matcher(rawTitle);
            if (!inAppendix && unit.matches() && !unit.group(3).isBlank()) {
                String title = repairTitle(rawTitle);
                out.add(new TextbookTreeBuilder.Block(1, title, "", block.page()));
                seenUnit = true;
                Matcher number = UNIT_NUMBER.matcher(title);
                if (number.find()) {
                    int value = Integer.parseInt(number.group(1));
                    unitNumbers.add(value);
                    if (block.page() > 0) {
                        unitPages.put(value, block.page());
                    }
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
            if (NAME_SHAPE.matcher(title).matches() && block.page() > 0) {
                if (pageBody == null) {
                    pageBody = bodyTextByPage(raw);
                }
                if (pageBody.getOrDefault(block.page(), "").contains(title)) {
                    // 同一页正文里原样出现了这个短标题（人名、卡片标签），说明它不是章节
                    demotedToBody++;
                    out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                    continue;
                }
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
            if (!inferredNumbers.isEmpty()) {
                warnings.add("已按扉页顺序补全单元编号：" + String.join("、", inferredNumbers)
                        + "（原导出只有单元名，编号是图片）");
            }
            missingUnitWarnings(unitNumbers, unitPages).forEach(warnings::add);
        }
        if (demotedToBody > 0) {
            warnings.add("有 " + demotedToBody + " 个「标题」实际是练习题、词表或版式信息，已并入正文");
        }
        return new TextbookStructureNormalizer.Result(out,
                new TextbookStructureNormalizer.Report(0, droppedFront, 0, 0, demotedToBody,
                        sourceChars, warnings));
    }

    /**
     * 单元扉页：某页出现 {@code In this unit, you will} 即视为单元第一页，
     * 该页第一个像标题的标题块就是单元名。返回「页码 → 标题块下标」。
     */
    private static Map<Integer, Integer> coverTitles(List<TextbookTreeBuilder.Block> raw) {
        Map<Integer, Integer> titles = new LinkedHashMap<>();
        for (TextbookTreeBuilder.Block block : raw) {
            if (block.page() <= 0) {
                continue;
            }
            String text = block.level() > 0
                    ? TextbookStructureNormalizer.cleanHeading(block.title())
                    : TextbookStructureNormalizer.cleanText(block.text());
            if (!COVER_MARKER.matcher(text).find()) {
                continue;
            }
            titles.putIfAbsent(block.page(), Integer.MIN_VALUE);
        }
        for (int index = 0; index < raw.size(); index++) {
            TextbookTreeBuilder.Block block = raw.get(index);
            if (block.level() <= 0 || !titles.containsKey(block.page())
                    || titles.get(block.page()) != Integer.MIN_VALUE) {
                continue;
            }
            String title = TextbookStructureNormalizer.cleanHeading(block.title());
            if (isCoverTitle(title)) {
                titles.put(block.page(), index);
            }
        }
        titles.values().removeIf(index -> index == Integer.MIN_VALUE);
        return titles;
    }

    private static boolean isCoverTitle(String title) {
        return !title.isBlank()
                && !COVER_NOISE.matcher(title).matches()
                && !title.endsWith("?")
                && title.length() <= MAX_COVER_TITLE_CHARS
                && title.split("\\s+").length <= MAX_COVER_TITLE_WORDS;
    }

    /**
     * 给扉页标题分配单元编号：自带 {@code UNIT n} 的用原文，缺失的按前后顺序推一个
     * （{@code We're Family!} 夹在 UNIT 1 和 UNIT 3 之间 → UNIT 2）。
     */
    private static Map<Integer, Integer> numberCovers(List<TextbookTreeBuilder.Block> raw,
                                                      Map<Integer, Integer> coverTitles,
                                                      List<String> inferred) {
        Map<Integer, Integer> numbers = new LinkedHashMap<>();
        int last = 0;
        for (Map.Entry<Integer, Integer> entry : coverTitles.entrySet()) {
            int index = entry.getValue();
            String title = repairTitle(TextbookStructureNormalizer.cleanHeading(raw.get(index).title()));
            Matcher number = UNIT_NUMBER.matcher(title);
            if (number.find()) {
                last = Integer.parseInt(number.group(1));
            } else {
                last = last + 1;
                inferred.add("UNIT " + last);
            }
            numbers.put(index, last);
        }
        return numbers;
    }

    /** 扉页标题 → 单元根标题；没有编号的补上 {@code UNIT n}。 */
    private static String unitTitle(int number, String rawTitle) {
        String title = repairTitle(rawTitle);
        return UNIT_NUMBER.matcher(title).find() ? title : "UNIT " + number + " " + title;
    }

    /**
     * 缺失单元的提示：给出「应该在的页码范围」，管理员据此重新导出或手工补一章
     * （扉页完全没文字时，代码无法凭空知道单元名）。
     */
    private static List<String> missingUnitWarnings(List<Integer> numbers, Map<Integer, Integer> pages) {
        if (numbers.isEmpty()) {
            return List.of();
        }
        int max = Collections.max(numbers);
        List<Integer> missing = IntStream.rangeClosed(1, max)
                .filter(number -> !numbers.contains(number))
                .boxed()
                .toList();
        List<String> warnings = new ArrayList<>(missing.size());
        for (int number : missing) {
            Integer from = pageBefore(number, pages);
            Integer to = pageAfter(number, pages);
            if (from != null && to != null) {
                warnings.add("未识别到 UNIT " + number + " 的单元扉页：第 " + from + " 页之后、第 " + to
                        + " 页之前没有标题。请重新导出并保留标题，"
                        + "或在草稿里手工补一个「UNIT " + number + " …」章节后重新导入");
            } else {
                warnings.add("未识别到 UNIT " + number + " 的单元扉页标题：请重新导出并保留标题，"
                        + "或在草稿里手工补一个「UNIT " + number + " …」章节后重新导入");
            }
        }
        return warnings;
    }

    private static Integer pageBefore(int number, Map<Integer, Integer> pages) {
        return pages.entrySet().stream()
                .filter(entry -> entry.getKey() < number)
                .max(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue)
                .orElse(null);
    }

    private static Integer pageAfter(int number, Map<Integer, Integer> pages) {
        return pages.entrySet().stream()
                .filter(entry -> entry.getKey() > number)
                .min(Map.Entry.comparingByKey())
                .map(Map.Entry::getValue)
                .orElse(null);
    }

    /** 每页正文（不含标题），用于判断短标题是不是正文里出现的卡片标签。 */
    private static Map<Integer, String> bodyTextByPage(List<TextbookTreeBuilder.Block> raw) {
        Map<Integer, StringBuilder> pages = new HashMap<>();
        for (TextbookTreeBuilder.Block block : raw) {
            if (block.level() > 0 || block.page() <= 0) {
                continue;
            }
            String text = TextbookStructureNormalizer.cleanText(block.text());
            if (!text.isEmpty()) {
                pages.computeIfAbsent(block.page(), key -> new StringBuilder()).append(text).append('\n');
            }
        }
        Map<Integer, String> result = new HashMap<>();
        pages.forEach((page, text) -> result.put(page, text.toString()));
        return result;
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
        // 句子被版面截断：Email Bill at（下半句在下一页）
        if (FRAGMENT_TAIL.matcher(title).find()) {
            return true;
        }
        return EXERCISE_START.matcher(title).find();
    }
}
