package com.triagedeck.learn.service;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;

import org.springframework.stereotype.Service;

/**
 * 教材文档解析入口：按扩展名/媒体类型分派到 docx 或 pdf，产出可编辑的草稿。
 *
 * <p>由后台任务调用（ADR-0041）：入参是磁盘路径而不是字节数组，解析进度经回调上报。
 * <b>永不自动入库</b>：解析质量取决于原文件结构，草稿必须由管理员校对后再调导入接口。
 * 老式 .doc 需要额外依赖（poi-scratchpad），这里直接提示另存为 .docx。</p>
 */
@Service
public class LearnTextbookParseService {

    private final LearnProperties properties;
    private final DocxTextbookParser docxParser = new DocxTextbookParser();
    private final PdfTextbookParser pdfParser = new PdfTextbookParser();

    public LearnTextbookParseService(LearnProperties properties) {
        this.properties = properties;
    }

    /** 解析文档为标题块 + 提示；进度 0..100，失败时抛出可读异常由调用方转成任务失败原因。 */
    public LearnParsedDocument parse(Path file, String fileName, String contentType, IntConsumer progress)
            throws IOException {
        String name = fileName == null ? "" : fileName.strip();
        String lower = name.toLowerCase(Locale.ROOT);
        String baseTitle = stripExtension(name);
        if (lower.endsWith(".docx") || isContentType(contentType, "wordprocessingml.document")) {
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                return docxParser.parse(in, baseTitle, properties.getMaxParseTextChars(), progress);
            }
        }
        if (lower.endsWith(".pdf") || isContentType(contentType, "pdf")) {
            return pdfParser.parse(file, baseTitle, properties.getMaxParsePages(), progress);
        }
        if (lower.endsWith(".doc")) {
            throw new UnsupportedDocumentException("老式 .doc 暂不支持，请在 Word 里另存为 .docx 后重新上传");
        }
        throw new UnsupportedDocumentException("只支持 .docx 与 .pdf；其它格式请改用 JSON 导入");
    }

    /** 把解析结果组装成与导入请求同构的草稿（学科/年级留空，由管理员填写）。 */
    public LearnTextbookDraft toDraft(LearnParsedDocument parsed) {
        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());
        List<String> warnings = new ArrayList<>(parsed.warnings());
        warnings.add("请补全学科与年级：错题定位按「学科 + 年级」精确匹配孩子的生效年级");
        return new LearnTextbookDraft(
                new LearnTextbookImportRequest.Textbook("", "", "", "", truncate(parsed.title(), 200)),
                chapters,
                warnings);
    }

    private static boolean isContentType(String contentType, String needle) {
        return contentType != null && contentType.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return truncate(base.isBlank() ? "未命名教材" : base, 200);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        String stripped = value.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }

    /** 不支持的文件类型：由后台任务转成 400 / FAILED，文案可直接展示。 */
    public static final class UnsupportedDocumentException extends RuntimeException {

        public UnsupportedDocumentException(String message) {
            super(message);
        }
    }
}
