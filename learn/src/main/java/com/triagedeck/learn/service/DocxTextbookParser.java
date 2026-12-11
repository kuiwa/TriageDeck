package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

/**
 * Word（.docx）教材解析：优先用段落样式判断标题层级。
 *
 * <p>Word 的 Heading 样式（中文 Word 的样式 id 常为 {@code 1}、{@code 2}）与
 * {@code outlineLvl} 是最可靠的章节信号；都没有时才退回「第X单元 / 1.1」这类编号正则。
 * 输出 {@link TextbookTreeBuilder.Block} 交给 {@link TextbookTreeBuilder#build} 组装。</p>
 *
 * <p>进度按「已处理正文元素 / 总数」回调（0..100），供后台任务展示（ADR-0041）；
 * 正文超过配置上限（默认 800 万字）直接失败，避免解压后体积放大拖垮进程。</p>
 */
public final class DocxTextbookParser {

    private static final Pattern UNIT = Pattern.compile("^第\\s*[一二三四五六七八九十百零〇\\d]+\\s*[单元讲课章节].{0,40}$");
    // 必须以字母/汉字开头，避免把「3.5 × 4 = 14。」这类算式误判成标题
    private static final Pattern SECTION = Pattern.compile("^\\d+(\\.\\d+)+\\s*[\\p{IsHan}A-Za-z].{0,40}$");
    private static final Pattern HEADING_STYLE = Pattern.compile("heading\\s*([1-6])");
    private static final Pattern NUMERIC_STYLE = Pattern.compile("[1-6]");
    private static final int MAX_HEADING_CHARS = 60;

    /**
     * @param maxTextChars 解压后的正文字符上限：正常教材远小于此值，超出说明文件异常或需要拆分
     */
    public LearnParsedDocument parse(InputStream in, String fallbackTitle, int maxTextChars,
                                     IntConsumer onProgress) throws IOException {
        IntConsumer progress = onProgress == null ? value -> { } : onProgress;
        List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String title = null;
        int headingCount = 0;
        int chars = 0;
        try (XWPFDocument document = new XWPFDocument(in)) {
            // 文档属性里的标题才是书名；第一个标题通常是「第一单元」，不能拿来当书名
            if (document.getProperties() != null && document.getProperties().getCoreProperties() != null) {
                String coreTitle = document.getProperties().getCoreProperties().getTitle();
                if (coreTitle != null && !coreTitle.isBlank()) {
                    title = coreTitle.strip();
                }
            }
            List<IBodyElement> elements = document.getBodyElements();
            int total = elements.size();
            int processed = 0;
            for (IBodyElement element : elements) {
                processed++;
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText() == null ? "" : paragraph.getText().strip();
                    if (!text.isEmpty()) {
                        chars += text.length();
                        requireWithinLimit(chars, maxTextChars);
                        int level = headingLevel(paragraph, text);
                        if (level > 0) {
                            headingCount++;
                            blocks.add(new TextbookTreeBuilder.Block(level, text, ""));
                        } else {
                            blocks.add(new TextbookTreeBuilder.Block(0, null, text));
                        }
                    }
                } else if (element instanceof XWPFTable table) {
                    String text = tableText(table);
                    if (!text.isEmpty()) {
                        chars += text.length();
                        requireWithinLimit(chars, maxTextChars);
                        blocks.add(new TextbookTreeBuilder.Block(0, null, text));
                    }
                }
                if (total > 0 && processed % 20 == 0) {
                    progress.accept(processed * 100 / total);
                }
            }
        }
        progress.accept(100);
        if (headingCount == 0) {
            warnings.add("未检测到标题样式，已按「全文」单章导入，建议在 Word 中用「标题 1/2」标记章节后重新解析");
        }
        return new LearnParsedDocument(
                title == null || title.isBlank() ? fallbackTitle : title,
                blocks,
                warnings);
    }

    private static void requireWithinLimit(int chars, int maxTextChars) {
        if (chars > maxTextChars) {
            throw new TextTooLargeException(chars, maxTextChars);
        }
    }

    private static int headingLevel(XWPFParagraph paragraph, String text) {
        String style = paragraph.getStyle();
        if (style != null) {
            String normalized = style.toLowerCase(Locale.ROOT).replace("-", " ").strip();
            var heading = HEADING_STYLE.matcher(normalized);
            if (heading.matches()) {
                return Integer.parseInt(heading.group(1));
            }
            if (NUMERIC_STYLE.matcher(normalized).matches()) {
                return Integer.parseInt(normalized);
            }
        }
        if (paragraph.getCTP() != null && paragraph.getCTP().getPPr() != null
                && paragraph.getCTP().getPPr().isSetOutlineLvl()) {
            int level = paragraph.getCTP().getPPr().getOutlineLvl().getVal().intValue();
            if (level >= 0 && level < 6) {
                return level + 1;
            }
        }
        if (text.length() > MAX_HEADING_CHARS) {
            return 0;
        }
        if (UNIT.matcher(text).matches()) {
            return 1;
        }
        if (SECTION.matcher(text).matches()) {
            return text.chars().filter(ch -> ch == '.').count() >= 2 ? 3 : 2;
        }
        return 0;
    }

    private static String tableText(XWPFTable table) {
        StringBuilder sb = new StringBuilder();
        for (XWPFTableRow row : table.getRows()) {
            StringBuilder line = new StringBuilder();
            for (XWPFTableCell cell : row.getTableCells()) {
                String value = cell.getText() == null ? "" : cell.getText().strip().replace('\n', ' ');
                if (value.isEmpty()) {
                    continue;
                }
                if (!line.isEmpty()) {
                    line.append(" | ");
                }
                line.append(value);
            }
            if (line.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    /** 正文超过上限：提示拆分，而不是让进程在解析中途耗尽内存。 */
    public static final class TextTooLargeException extends RuntimeException {

        private final int chars;
        private final int limit;

        TextTooLargeException(int chars, int limit) {
            super("docx has " + chars + " characters, limit " + limit);
            this.chars = chars;
            this.limit = limit;
        }

        public int chars() {
            return chars;
        }

        public int limit() {
            return limit;
        }
    }
}
