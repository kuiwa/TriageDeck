package com.triagedeck.learn.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.config.LearnProperties;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * 教材文档解析入口：按扩展名/媒体类型分派到 docx 或 pdf，产出可编辑的草稿。
 *
 * <p><b>永不自动入库</b>：解析质量取决于原文件结构，草稿必须由管理员校对后再调导入接口。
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

    public LearnTextbookDraft parse(String fileName, String contentType, byte[] bytes) {
        String name = fileName == null ? "" : fileName.strip();
        String lower = name.toLowerCase(Locale.ROOT);
        if (bytes == null || bytes.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (bytes.length > properties.getMaxDocumentBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        LearnParsedDocument parsed;
        try {
            if (lower.endsWith(".docx") || isContentType(contentType, "vnd.openxmlformats-officedocument.wordprocessingml.document")) {
                parsed = docxParser.parse(new ByteArrayInputStream(bytes), stripExtension(name));
            } else if (lower.endsWith(".pdf") || isContentType(contentType, "pdf")) {
                parsed = pdfParser.parse(bytes, stripExtension(name), properties.getMaxParsePages());
            } else if (lower.endsWith(".doc")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "legacy .doc is not supported; save as .docx first");
            } else {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "only .docx and .pdf can be parsed; use JSON import for other formats");
            }
        } catch (PdfTextbookParser.PdfPageLimitExceededException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "pdf has " + exception.pages() + " pages, limit " + exception.limit());
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "failed to parse document");
        }

        List<LearnTextbookImportRequest.Chapter> chapters = TextbookTreeBuilder.build(parsed.blocks());
        if (chapters.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "no text found in document");
        }
        List<String> warnings = new ArrayList<>(parsed.warnings());
        warnings.add("请补全学科与年级：错题定位按「学科 + 年级」精确匹配孩子的生效年级");
        return new LearnTextbookDraft(
                new LearnTextbookImportRequest.Textbook(
                        "", "", "", "", truncate(parsed.title(), 200)),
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
        return value.length() <= max ? value : value.substring(0, max);
    }
}
