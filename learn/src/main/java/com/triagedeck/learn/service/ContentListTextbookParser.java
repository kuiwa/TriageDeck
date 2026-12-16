package com.triagedeck.learn.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * MinerU JSON 解析（ADR-0045 §1）。
 *
 * <p>兼容三种形状：</p>
 * <ul>
 *   <li>旧版中间结果 {@code {pdf_info:[{page_idx, para_blocks:[...]}]}}（3.x 的 middle.json，
 *       标题形如 {@code {"type":"title","level":2,"lines":[{"spans":[{"content":"…"}]}]}}）；</li>
 *   <li>V2 结构化内容 {@code {pages:[{page_idx, blocks:[...]}]}}；</li>
 *   <li>V1 扁平 {@code [{type,text,text_level,page_idx,...}]}（或 {@code content_list}）。</li>
 * </ul>
 *
 * <p>相比 Markdown，这里能拿到块类型与页码：标题只认第一个 {@code doc_title}，
 * 页眉页脚/页码/图片/公式显式丢弃并计数，表格转纯文本但仍按行可召回。</p>
 */
public final class ContentListTextbookParser {

    private static final int MIN_LEVEL = 1;
    private static final int MAX_LEVEL = 6;
    private static final int DEFAULT_LEVEL = 2;

    private final ObjectMapper objectMapper;

    public ContentListTextbookParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public LearnParsedDocument parse(InputStream in, String fallbackTitle) throws IOException {
        JsonNode root = objectMapper.readTree(in);
        State state = new State();
        List<TextbookTreeBuilder.Block> blocks = new ArrayList<>();

        if (root.path("textbook").isObject() && root.path("chapters").isArray()) {
            // 网站导出的草稿 {textbook, chapters}（ADR-0069 #116）：重新上传后按章节树还原
            state.title = root.path("textbook").path("title").asText("");
            for (JsonNode chapter : root.path("chapters")) {
                readDraftChapter(chapter, 1, state, blocks);
            }
            state.warn("已按网站导出的草稿结构导入；知识点将根据章节结构重新生成");
        } else if (root.path("pdf_info").isArray()) {
            for (JsonNode page : root.path("pdf_info")) {
                int pageNumber = page.path("page_idx").asInt(0) + 1;
                for (JsonNode block : page.path("para_blocks")) {
                    readBlock(block, pageNumber, state, blocks);
                }
            }
        } else if (root.path("pages").isArray()) {
            for (JsonNode page : root.path("pages")) {
                int pageNumber = page.path("page_idx").asInt(0) + 1;
                JsonNode pageBlocks = page.path("blocks");
                if (!pageBlocks.isArray()) {
                    pageBlocks = page.path("para_blocks");
                }
                for (JsonNode block : pageBlocks) {
                    readBlock(block, pageNumber, state, blocks);
                }
            }
        } else if (root.isArray()) {
            for (JsonNode block : root) {
                readBlock(block, pageOf(block), state, blocks);
            }
        } else if (root.path("content_list").isArray()) {
            for (JsonNode block : root.path("content_list")) {
                readBlock(block, pageOf(block), state, blocks);
            }
        } else {
            throw new UnsupportedDocumentException(
                    "JSON 里没有 pdf_info / pages / content_list，请确认上传的是 MinerU 的解析结果");
        }

        if (blocks.stream().noneMatch(block -> block.level() > 0)) {
            state.warn("JSON 里没有可识别的标题，已按「全文」单章导入，请检查导出选项");
        }
        if (state.imagesDropped > 0) {
            state.warn("已忽略 " + state.imagesDropped + " 个图片块（教材图片不落盘，减少存储与外链依赖）");
        }
        if (state.equationsDropped > 0) {
            state.warn("已忽略 " + state.equationsDropped + " 个公式块");
        }
        if (state.noiseDropped > 0) {
            state.warn("已忽略 " + state.noiseDropped + " 个页眉/页脚/页码块");
        }
        if (state.extraTitles > 0) {
            state.warn("发现 " + state.extraTitles + " 个额外的书名标题，已降级为正文（书名只取第一个）");
        }
        String title = state.title == null || state.title.isBlank() ? fallbackTitle : state.title.strip();
        return new LearnParsedDocument(title, blocks, state.warnings);
    }

    /** 读取网站导出的章节节点（textbook/chapters 形状），层级按嵌套深度还原。 */
    private void readDraftChapter(JsonNode chapter, int depth, State state,
                                  List<TextbookTreeBuilder.Block> blocks) {
        String title = chapter.path("title").asText("").strip();
        int page = chapter.path("pageFrom").isNumber() ? chapter.path("pageFrom").asInt() : 0;
        if (!title.isEmpty()) {
            blocks.add(new TextbookTreeBuilder.Block(Math.min(depth, MAX_LEVEL), title, "", page));
        }
        String content = chapter.path("content").asText("");
        if (!content.isBlank()) {
            blocks.add(new TextbookTreeBuilder.Block(0, null, content.strip(), page));
        }
        for (JsonNode child : chapter.path("children")) {
            readDraftChapter(child, depth + 1, state, blocks);
        }
    }

    private void readBlock(JsonNode block, int page, State state,
                           List<TextbookTreeBuilder.Block> blocks) {
        String type = block.path("type").asText("");
        switch (type) {
            case "doc_title" -> {
                String text = textOf(block);
                if (state.title == null && !text.isBlank()) {
                    state.title = text;
                } else if (!text.isBlank()) {
                    state.extraTitles++;
                    blocks.add(new TextbookTreeBuilder.Block(0, null, text, page));
                }
            }
            case "paragraph_title", "title", "heading" -> {
                String text = textOf(block);
                if (!text.isBlank()) {
                    blocks.add(new TextbookTreeBuilder.Block(levelOf(block, DEFAULT_LEVEL), text, "", page));
                }
            }
            case "image", "chart", "figure" -> state.imagesDropped++;
            case "image_caption", "chart_caption", "image_footnote", "chart_footnote" ->
                    state.noiseDropped++;
            case "equation", "interline_equation" -> state.equationsDropped++;
            case "header", "footer", "page_number", "page_footnote", "aside_text" -> state.noiseDropped++;
            case "table" -> {
                String table = tableText(block, state);
                if (!table.isBlank()) {
                    blocks.add(new TextbookTreeBuilder.Block(0, null, table, page));
                }
            }
            default -> {
                String text = textOf(block);
                if (text.isBlank()) {
                    return;
                }
                int level = levelOf(block, 0);
                blocks.add(level > 0
                        ? new TextbookTreeBuilder.Block(level, text, "", page)
                        : new TextbookTreeBuilder.Block(0, null, text, page));
            }
        }
    }

    /**
     * 取块文本：
     * 1. V1 的 {@code text} / {@code content}；
     * 2. 旧版与 V2 的 {@code lines[].spans[].content}（表格 span 用 {@code html}）。
     * {@code merge_prev=true} 的文本块与上一块是同一段被切开，直接首尾相接。
     */
    private static String textOf(JsonNode block) {
        String direct = block.path("text").asText("");
        if (direct.isBlank()) {
            direct = flatten(block.path("content"));
        }
        StringBuilder sb = new StringBuilder(direct == null ? "" : direct.strip());
        JsonNode lines = block.path("lines");
        if (lines.isArray()) {
            for (JsonNode line : lines) {
                for (JsonNode span : line.path("spans")) {
                    String piece = span.path("content").asText("");
                    if (piece.isBlank()) {
                        continue;
                    }
                    if (!sb.isEmpty()) {
                        sb.append(' ');
                    }
                    sb.append(piece.strip());
                }
            }
        }
        return sb.toString().strip();
    }

    /** 表格：先拼 caption，再把 table_body 的 HTML 转成按行的纯文本。 */
    private static String tableText(JsonNode block, State state) {
        StringBuilder sb = new StringBuilder();
        JsonNode children = block.path("blocks");
        if (children.isArray()) {
            for (JsonNode child : children) {
                String childType = child.path("type").asText("");
                if ("table_body".equals(childType)) {
                    String html = htmlOf(child);
                    String plain = htmlToText(html);
                    if (!plain.isBlank()) {
                        if (!sb.isEmpty()) {
                            sb.append('\n');
                        }
                        sb.append(plain);
                        state.tableBodies++;
                    }
                } else if (childType.endsWith("caption") && sb.isEmpty()) {
                    String caption = textOf(child);
                    if (!caption.isBlank()) {
                        sb.append(caption.strip());
                    }
                }
            }
        }
        if (sb.isEmpty()) {
            String body = block.path("table_body").asText("");
            if (body.isBlank()) {
                body = flatten(block.path("content"));
            }
            String plain = htmlToText(body);
            if (!plain.isBlank()) {
                sb.append(plain);
                state.tableBodies++;
            }
        }
        return sb.toString();
    }

    /** 从 table_body 的子 span 里取 HTML（旧版放在 {@code spans[].html}）。 */
    private static String htmlOf(JsonNode block) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode line : block.path("lines")) {
            for (JsonNode span : line.path("spans")) {
                String html = span.path("html").asText("");
                if (!html.isBlank()) {
                    sb.append(html);
                }
            }
        }
        return sb.toString();
    }

    /** 去掉标签，`</tr>` / `<br>` 转换行；连续空格压成一个。 */
    static String htmlToText(String html) {
        if (html == null || html.isBlank()) {
            return "";
        }
        String text = html.replaceAll("(?i)</t[dh]>", " ")
                .replaceAll("(?i)</tr>", "\n")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">");
        return text.replaceAll("[ \\t]+", " ").replaceAll("\\n\\s*\\n+", "\n").strip();
    }

    /** 递归拼出 V1/V2 的 content 文本。 */
    static String flatten(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText("");
        }
        if (node.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode item : node) {
                String piece = flatten(item);
                if (piece.isBlank()) {
                    continue;
                }
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(piece.strip());
            }
            return sb.toString();
        }
        if (node.isObject()) {
            for (String key : List.of("content", "text", "paragraph_content")) {
                String piece = flatten(node.path(key));
                if (!piece.isBlank()) {
                    return piece;
                }
            }
        }
        return "";
    }

    private static int pageOf(JsonNode block) {
        int page = block.path("page_idx").asInt(-1);
        if (page < 0) {
            page = block.path("page").asInt(-1);
        }
        return page < 0 ? 0 : page + 1;
    }

    /** 取 level / text_level；非法时返回 fallback（标题默认 2，正文默认 0）。 */
    private static int levelOf(JsonNode block, int fallback) {
        int level = block.path("level").asInt(0);
        if (level <= 0) {
            level = block.path("text_level").asInt(0);
        }
        return level < MIN_LEVEL || level > MAX_LEVEL ? fallback : level;
    }

    private static final class State {
        String title;
        int imagesDropped;
        int equationsDropped;
        int noiseDropped;
        int extraTitles;
        int tableBodies;
        final List<String> warnings = new ArrayList<>();

        void warn(String message) {
            warnings.add(message);
        }
    }

    /** 不是 MinerU JSON：由后台任务转成可读的失败原因。 */
    public static final class UnsupportedDocumentException extends RuntimeException {

        UnsupportedDocumentException(String message) {
            super(message);
        }
    }
}
