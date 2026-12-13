package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 把「样式层级」改写为「语义层级」（ADR-0045 §2）。
 *
 * <p>MinerU 导出的 docx / JSON 里，标题样式混装课文名、作者名、活动名和目录行：
 * 人教版七年级上册实跑得到 43 个顶级章节，「目录」「朱自清」都成了章。这里按内容规则
 * 重建 单元 → 课文 → 栏目 三级，并剔除目录、前置页与作者行。</p>
 *
 * <p><b>规则顺序是契约</b>：单元必须早于「作者行」判断，否则「第二单元」会被当成作者名丢弃
 * （原型实测 6 个单元只剩 1 个）。</p>
 *
 * <p>一条语义规则都没命中时整体回退到原始层级：语文教材的规则不能拿去误伤数学、英语教材。</p>
 */
public final class TextbookStructureNormalizer {

    private static final Pattern TOC = Pattern.compile("^目\\s*录$");
    private static final Pattern UNIT = Pattern.compile("^第[一二三四五六七八九十百零〇\\d]+单元.*$");
    private static final Pattern LESSON = Pattern.compile("^(\\d{1,2}\\s*[\\p{IsHan}《]|《[^》]{1,20}》).*$");
    private static final Pattern COLUMN = Pattern.compile(
            "^(预\\s*习|阅读提示|思考[·・.]?探究[·・.]?积累|读读写写|写作|阅读综合实践|"
                    + "专题学习活动|名著导读|整本书阅读|任务[一二三]).*$");
    private static final Pattern DEMOTE = Pattern.compile(
            "^(链接材料[:：]?|提示[:：]?|新教材最新配套同步资料|新教材最新配套同步资源|"
                    + "本册封面及单元页图片说明|阅读).*$");
    /** 作者名候选；是否真的丢弃还要看上下文（ADR-0046 §2.2）。 */
    private static final Pattern AUTHOR = Pattern.compile("^[\\p{IsHan}·]{2,5}$");
    /** 「…四首 / 二则 / 三篇」课文下的篇目标题，如《古代诗歌四首》里的「观沧海」。 */
    private static final Pattern VERSE_LESSON = Pattern.compile(".*[二两三四五六七八九十]\\s*(首|则|篇)$");
    private static final Pattern VERSE_SUBTITLE = Pattern.compile("^[\\p{IsHan}·]{2,16}$");
    /** 附录/后记单独成根，不再挂到最后一个单元里。 */
    private static final Pattern APPENDIX = Pattern.compile("^(后记|编后记|附录|索引|致谢)$");
    /** 文末封面页残留：学科名或「义务教育教科书」。 */
    private static final Pattern BACK_COVER = Pattern.compile(
            "^(语文|数学|英语|物理|化学|生物|历史|地理|道德与法治|义务教育.{0,6}教科书|教科书)$");
    /** 练习题条目：MinerU 常把「三解释下列加点的词。」这类编号段落标成标题。 */
    private static final Pattern EXERCISE_ITEM = Pattern.compile(
            "^([一二三四五六七八九十]+[、.．]|\\d+[、.．]|\\d+\\)|[（(][一二三四五六七八九十\\d]+[）)]).*$");
    private static final Pattern SENTENCE_END = Pattern.compile(".*[。！？]\\s*$");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    /**
     * MinerU 把课文注释标记渲染成独立的小写字母（{@code 春<sup>a</sup>}、{@code 峨眉山月歌 a 李白}）。
     * 去掉紧贴汉字、且本身不是英文单词一部分的单个 a–h。
     */
    private static final Pattern SUP_MARK = Pattern.compile(
            "(?<=[\\p{IsHan}）)》】])[ \\t]*[a-h](?=[ \\t]*[\\p{IsHan}]|$)");

    private static final int MAX_LESSON_CHARS = 40;
    private static final int MAX_SHORT_HEADING_CHARS = 24;

    /** 连续汉字被空格拆成单字的情形：{@code 义 务 教 育}、{@code 目 录}。 */
    private static final Pattern JOIN_SPLIT_CHARS = Pattern.compile(
            "[\\p{IsHan}]+(?: +[\\p{IsHan}]+)+");

    private TextbookStructureNormalizer() {
    }

    /** 归一化报告：各类丢弃计数 + 面向管理员的提示。 */
    public record Report(
            int droppedToc,
            int droppedFront,
            int droppedAuthors,
            int demoted,
            int demotedToBody,
            long sourceChars,
            List<String> warnings) {

        public static Report empty() {
            return new Report(0, 0, 0, 0, 0, 0, List.of());
        }
    }

    public record Result(List<TextbookTreeBuilder.Block> blocks, Report report) {
    }

    public static Result normalize(List<TextbookTreeBuilder.Block> raw) {
        if (raw == null || raw.isEmpty()) {
            return new Result(List.of(), Report.empty());
        }
        long sourceChars = raw.stream()
                .mapToLong(block -> block.level() > 0
                        ? length(block.title())
                        : length(block.text()))
                .sum();
        // 英语教材用 UNIT / 附录重建；语文规则拿去套会整体失效（ADR-0046 §2.3）。
        if (EnglishTextbookNormalizer.matches(raw)) {
            return EnglishTextbookNormalizer.normalize(raw, sourceChars);
        }
        if (!hasSemanticStructure(raw)) {
            return new Result(raw, new Report(0, 0, 0, 0, 0, sourceChars, List.of(
                    "未识别到单元 / 课文 / 栏目结构，已沿用文件自带的标题层级；请人工核对章节树")));
        }
        long unitHeadings = raw.stream()
                .filter(block -> block.level() > 0 && isUnit(cleanHeading(block.title())))
                .count();
        // 少于 2 个单元就不做语文式改写：单「单元」的文档可能是英/数教材，
        // 硬套规则会把首个单元之前的真实章节当封面丢掉。
        if (unitHeadings < 2) {
            return new Result(raw, new Report(0, 0, 0, 0, 0, sourceChars, List.of(
                    "只识别到 " + unitHeadings + " 个单元，已沿用文件自带的标题层级；如属语文教材请核对标题")));
        }
        return normalizeChinese(raw, sourceChars);
    }

    /**
     * 中文教材：单元 → 课文 → 栏目（ADR-0045 §2，ADR-0046 §2.2）。
     *
     * <p>作者行与篇目名都是 2–5 个汉字，只能靠上下文区分：作者出现在「编号课文」之后、
     * 「栏目」之前；而《古代诗歌四首》里的「观沧海」后面跟的是另一首诗，必须保留。</p>
     */
    private static Result normalizeChinese(List<TextbookTreeBuilder.Block> raw, long sourceChars) {
        List<TextbookTreeBuilder.Block> out = new ArrayList<>(raw.size());
        List<String> warnings = new ArrayList<>();
        int droppedToc = 0;
        int droppedFront = 0;
        int droppedAuthors = 0;
        int demoted = 0;
        int demotedToBody = 0;
        boolean inToc = false;
        boolean seenUnit = false;
        // 「…四首 / 二则」课文打开后，后续无编号短标题按篇处理，直到下一个单元/课文
        boolean verseLesson = false;
        String previousTitle = "";
        int previousLevel = 0;
        // 只有足够长的文档才用「文末 10%」判断封面页，短文档（测试/节选）不适用
        int endThreshold = raw.size() < 20 ? Integer.MAX_VALUE : raw.size() - Math.max(3, raw.size() / 10);

        for (int index = 0; index < raw.size(); index++) {
            TextbookTreeBuilder.Block block = raw.get(index);
            boolean heading = block.level() > 0;
            String title = heading ? cleanHeading(block.title()) : "";
            String text = heading ? "" : cleanText(block.text());

            if (heading && TOC.matcher(title).matches()) {
                inToc = true;
                droppedToc++;
                continue;
            }
            if (inToc) {
                if (heading && isStructural(title)) {
                    inToc = false;
                } else {
                    droppedToc++;
                    continue;
                }
            }
            if (!seenUnit) {
                if (heading && isUnit(title)) {
                    seenUnit = true;
                } else {
                    droppedFront++;
                    continue;
                }
            }
            if (!heading) {
                if (!text.isEmpty()) {
                    out.add(new TextbookTreeBuilder.Block(0, null, text, block.page()));
                }
                continue;
            }
            if (title.isEmpty()) {
                continue;
            }
            if (isUnit(title)) {
                out.add(new TextbookTreeBuilder.Block(1, title, "", block.page()));
                verseLesson = false;
                previousTitle = title;
                previousLevel = 1;
                continue;
            }
            if (isLesson(title)) {
                out.add(new TextbookTreeBuilder.Block(2, title, "", block.page()));
                verseLesson = VERSE_LESSON.matcher(title).matches();
                previousTitle = title;
                previousLevel = 2;
                continue;
            }
            if (isColumn(title)) {
                out.add(new TextbookTreeBuilder.Block(3, title, "", block.page()));
                previousTitle = title;
                previousLevel = 3;
                continue;
            }
            // 附录必须早于「篇目」判断：后记跟在「…四则」课文后面，否则会被当成篇目挂进去
            if (APPENDIX.matcher(title).matches()) {
                out.add(new TextbookTreeBuilder.Block(1, title, "", block.page()));
                verseLesson = false;
                previousTitle = title;
                previousLevel = 1;
                continue;
            }
            if (verseLesson && VERSE_SUBTITLE.matcher(title).matches()) {
                out.add(new TextbookTreeBuilder.Block(3, title, "", block.page()));
                previousTitle = title;
                previousLevel = 3;
                continue;
            }
            if (index >= endThreshold && BACK_COVER.matcher(title).matches()) {
                demotedToBody++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            if (DEMOTE.matcher(title).matches()) {
                demoted++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            if (isAuthorLine(title, previousTitle, previousLevel, raw, index)) {
                droppedAuthors++;
                continue;
            }
            if (looksLikeProse(title)) {
                demotedToBody++;
                out.add(new TextbookTreeBuilder.Block(0, null, title, block.page()));
                continue;
            }
            demoted++;
            out.add(new TextbookTreeBuilder.Block(2, title, "", block.page()));
            previousTitle = title;
            previousLevel = 2;
        }

        if (droppedToc > 0) {
            warnings.add("已跳过目录页（" + droppedToc + " 块）；如需保留目录，请在草稿里手工补充");
        }
        if (droppedFront > 0) {
            warnings.add("已跳过首个单元之前的封面 / 版权页（" + droppedFront + " 块）");
        }
        if (droppedAuthors > 0) {
            warnings.add("已把 " + droppedAuthors + " 行作者署名并入丢弃项；如属正文请手工补回");
        }
        if (demoted > 0) {
            warnings.add("有 " + demoted + " 个标题无法判定层级，已按课文层（二级）处理；请重点核对");
        }
        if (demotedToBody > 0) {
            warnings.add("有 " + demotedToBody + " 个「标题」实际是练习题或整句，已并入正文");
        }
        return new Result(out, new Report(droppedToc, droppedFront, droppedAuthors, demoted,
                demotedToBody, sourceChars, warnings));
    }

    /**
     * 作者行只在「编号课文之后 + 下一个标题是栏目」时丢弃（ADR-0046 §2.2）。
     * 少了上下文条件，`观沧海`、`咏雪` 这类两三个字的篇目会被当作者删掉。
     */
    private static boolean isAuthorLine(String title, String previousTitle, int previousLevel,
                                        List<TextbookTreeBuilder.Block> raw, int index) {
        if (!AUTHOR.matcher(title).matches() || previousLevel != 2) {
            return false;
        }
        if (!LESSON.matcher(previousTitle).matches()) {
            return false;
        }
        for (int next = index + 1; next < raw.size(); next++) {
            TextbookTreeBuilder.Block block = raw.get(next);
            if (block.level() > 0) {
                return isColumn(cleanHeading(block.title()));
            }
        }
        return false;
    }

    /** 至少要认出单元，否则视为规则不适配（非语文教材）。 */
    private static boolean hasSemanticStructure(List<TextbookTreeBuilder.Block> raw) {
        for (TextbookTreeBuilder.Block block : raw) {
            if (block.level() > 0 && isUnit(cleanHeading(block.title()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 「标题」其实是正文的情形：编号练习题、以句号结尾的整句、省略号占位。
     * 这些若保留为章节，会凭空多出几十个空章（人教版实测 68 个）。
     */
    private static boolean looksLikeProse(String title) {
        if (title.length() <= 1) {
            return true;
        }
        if (title.length() > MAX_LESSON_CHARS) {
            return true;
        }
        if (title.contains("……")) {
            return true;
        }
        if (SENTENCE_END.matcher(title).matches() && title.length() >= 5) {
            return true;
        }
        return EXERCISE_ITEM.matcher(title).matches() && title.length() > 8;
    }

    private static boolean isStructural(String title) {
        return isUnit(title) || isLesson(title) || isColumn(title);
    }

    private static boolean isUnit(String title) {
        return title.length() <= MAX_SHORT_HEADING_CHARS + 8 && UNIT.matcher(title).matches();
    }

    private static boolean isLesson(String title) {
        return title.length() <= MAX_LESSON_CHARS && LESSON.matcher(title).matches();
    }

    private static boolean isColumn(String title) {
        return title.length() <= MAX_SHORT_HEADING_CHARS && COLUMN.matcher(title).matches();
    }

    /**
     * 标题清洗：去 HTML（MinerU 用 {@code <sup>a</sup>} 标注释文/注释）、空格归一、
     * 删汉字之间的半角空格（{@code 义 务 教 育} → {@code 义务教育}）、去上标残留。
     */
    static String cleanHeading(String value) {
        if (value == null) {
            return "";
        }
        String text = HTML_TAG.matcher(value).replaceAll("");
        text = normalizeSpaces(text);
        text = SUP_MARK.matcher(text).replaceAll("");
        return text.replaceAll(" {2,}", " ").strip();
    }

    /** 正文清洗：去 HTML 标签、归一空格；不动尾字母（可能是英文单词）。 */
    static String cleanText(String value) {
        if (value == null) {
            return "";
        }
        return normalizeSpaces(HTML_TAG.matcher(value).replaceAll("")).strip();
    }

    /**
     * 全角/EM 空格与其他空白一样先归一成半角，再跑「单字被空格拆开」的合并：
     * {@code 义　务　教　育 → 义务教育}、{@code 咏　雪 → 咏雪}。
     * 词与词之间的空格（{@code 第一单元 小数乘法}）仍必须保留。
     */
    private static String normalizeSpaces(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replace('\u2002', ' ')
                .replace('\u2003', ' ')
                .replace('\u3000', ' ');
        text = JOIN_SPLIT_CHARS.matcher(text).replaceAll(match -> joinIfSingleChars(match.group()));
        return text.replaceAll(" {2,}", " ");
    }

    /** 一段「汉字 + 若干空格 + 汉字」；若每个连续汉字段都只有一个字，就把空格删掉。 */
    private static String joinIfSingleChars(String run) {
        String[] pieces = run.split(" +");
        for (String piece : pieces) {
            if (piece.length() > 1) {
                return run;
            }
        }
        return run.replace(" ", "");
    }

    private static int length(String value) {
        return value == null ? 0 : value.strip().length();
    }
}
