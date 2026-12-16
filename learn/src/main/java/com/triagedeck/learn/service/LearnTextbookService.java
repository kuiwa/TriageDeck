package com.triagedeck.learn.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnLinkedChildView;
import com.triagedeck.learn.api.LearnTextbookDetailView;
import com.triagedeck.learn.api.LearnTextbookDraft;
import com.triagedeck.learn.api.LearnTextbookImportRequest;
import com.triagedeck.learn.api.LearnTextbookView;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.repo.LearnTextbookRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * 教材目录与 RAG 切片导入。
 *
 * <p>仓库只内置自编示例教材（{@link TextbookSource#BUILTIN}），真实教材由管理员通过导入接口
 * 上传已获授权的内容（{@link TextbookSource#UPLOADED}）——不内置任何受版权保护的教材原文。</p>
 */
@Service
public class LearnTextbookService {

    private final LearnTextbookRepository repository;
    private final LearnProperties properties;

    public LearnTextbookService(LearnTextbookRepository repository, LearnProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<com.triagedeck.learn.api.LearnTextbookOptionView> options() {
        return repository.findTextbookOptions();
    }

    @Transactional(readOnly = true)
    public List<LearnTextbookView> list(String subject, String grade) {
        return repository.findTextbooks(normalize(subject), normalize(grade));
    }

    @Transactional(readOnly = true)
    public LearnTextbookDetailView detail(UUID id) {
        return repository.findTextbook(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @Transactional
    public LearnTextbookDetailView importTextbook(String createdBy, LearnTextbookImportRequest request,
                                                  TextbookSource source) {
        LearnTextbookImportRequest.Textbook meta = request.textbook();
        String subject = normalize(meta.subject());
        String grade = normalize(meta.grade());
        String publisher = normalize(meta.publisher());
        String edition = normalize(meta.edition());
        String title = normalize(meta.title());
        if (subject.isEmpty() || grade.isEmpty() || title.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        if (title.length() > 200 || subject.length() > 32 || grade.length() > 16) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        repository.findIdByKey(subject, grade, publisher, edition).ifPresent(existingId -> {
            LearnTextbookDetailView existing = repository.findTextbook(existingId).orElse(null);
            if (existing != null && TextbookSource.BUILTIN.name().equals(existing.source())
                    && source == TextbookSource.UPLOADED) {
                // 内置示例只由镜像维护，管理员导入不得覆盖（ADR-0037 §4）
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            repository.deleteTextbook(existingId);
        });

        UUID textbookId = UUID.randomUUID();
        Instant now = Instant.now();
        repository.insertTextbook(textbookId, subject, grade, publisher, edition, title,
                source.name(), createdBy, now);
        for (int i = 0; i < request.chapters().size(); i++) {
            insertChapter(textbookId, null, "", i + 1, request.chapters().get(i), now);
        }
        return repository.findTextbook(textbookId)
                .orElseThrow(() -> new IllegalStateException("textbook vanished after insert"));
    }

    @Transactional(readOnly = true)
    public List<LearnLinkedChildView> linkedChildren(UUID id) {
        if (repository.findTextbook(id).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return repository.findLinkedChildren(id);
    }

    /**
     * 删除教材（ADR-0069 #48）：若仍有孩子档案引用该教材，必须显式确认（force=true）才删除；
     * 删除后这些孩子档案的对应年级会标记为教材失效，提示用户修改或删除后重新添加。
     */
    @Transactional
    public void delete(UUID id, boolean force) {
        LearnTextbookDetailView existing = repository.findTextbook(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (TextbookSource.BUILTIN.name().equals(existing.source())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<LearnLinkedChildView> linked = repository.findLinkedChildren(id);
        if (!force && !linked.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "有 " + linked.size() + " 个孩子档案正在使用该教材，请确认后再删除");
        }
        repository.deleteTextbook(id);
    }

    /** 递归写入章节、知识点与切片；path 用「 / 」拼层级，供检索结果定位。 */
    private void insertChapter(UUID textbookId, UUID parentId, String parentPath, int ordinal,
                               LearnTextbookImportRequest.Chapter chapter, Instant now) {
        String title = normalize(chapter.title());
        if (title.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String path = parentPath.isEmpty() ? title : parentPath + " / " + title;
        if (path.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        UUID chapterId = UUID.randomUUID();
        repository.insertChapter(chapterId, textbookId, parentId, ordinal, title, path,
                chapter.pageFrom(), chapter.pageTo(), now);

        List<UUID> pointIds = new ArrayList<>();
        List<String> pointNames = new ArrayList<>();
        List<String> pointDescriptions = new ArrayList<>();
        if (chapter.knowledgePoints() != null) {
            // 同一章节内 code 重复时后者覆盖：导出改回传、人工录入都会重复，
            // 直接撞唯一索引会变成 500，很难排查（ADR-0039）
            Map<String, LearnTextbookImportRequest.KnowledgePoint> byCode = new LinkedHashMap<>();
            for (LearnTextbookImportRequest.KnowledgePoint point : chapter.knowledgePoints()) {
                byCode.put(normalize(point.code()), point);
            }
            for (LearnTextbookImportRequest.KnowledgePoint point : byCode.values()) {
                String code = normalize(point.code());
                String name = normalize(point.name());
                if (code.isEmpty() || name.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
                }
                UUID pointId = UUID.randomUUID();
                repository.insertKnowledgePoint(pointId, chapterId, code, name,
                        normalize(point.description()));
                pointIds.add(pointId);
                pointNames.add(name);
                pointDescriptions.add(normalize(point.description()));
            }
        }
        insertContentChunks(textbookId, chapterId, path, chapter.content(),
                pointIds, pointNames, pointDescriptions);

        List<LearnTextbookImportRequest.Chapter> children = chapter.children();
        if (children != null) {
            for (int i = 0; i < children.size(); i++) {
                insertChapter(textbookId, chapterId, path, i + 1, children.get(i), now);
            }
        }
    }

    /**
     * 写入切片。正文统一加 {@code 章节：<path>} 前缀：错题标签常常只写「比喻」「济南的冬天」，
     * 没有路径时这类查询只能靠正文里偶然出现的字，命中率很低（ADR-0045 §6）。
     */
    private void insertContentChunks(UUID textbookId, UUID chapterId, String path, String content,
                                     List<UUID> pointIds, List<String> pointNames,
                                     List<String> pointDescriptions) {
        StringBuilder body = new StringBuilder("章节：").append(path);
        String text = content == null ? "" : content.strip();
        if (text.isEmpty()) {
            // 没有原文时补上知识点，保证检索至少能按知识点名称命中
            for (int i = 0; i < pointNames.size(); i++) {
                body.append('\n').append("知识点：").append(pointNames.get(i));
                if (!pointDescriptions.get(i).isEmpty()) {
                    body.append('：').append(pointDescriptions.get(i));
                }
            }
        } else {
            body.append('\n').append(text);
        }
        int max = properties.getMaxChunkChars();
        int ordinal = 0;
        for (String piece : split(body.toString(), max)) {
            UUID pointId = pointIds.isEmpty() ? null : pointIds.get(Math.min(ordinal, pointIds.size() - 1));
            repository.insertChunk(UUID.randomUUID(), textbookId, chapterId, pointId, ordinal,
                    piece, piece.length());
            ordinal++;
        }
    }

    private static List<String> split(String text, int max) {
        List<String> pieces = new ArrayList<>();
        String remaining = text;
        while (remaining.length() > max) {
            int cut = remaining.lastIndexOf('\n', max);
            if (cut <= 0) {
                cut = max;
            }
            pieces.add(remaining.substring(0, cut));
            remaining = remaining.substring(cut).stripLeading();
        }
        if (!remaining.isEmpty()) {
            pieces.add(remaining);
        }
        return pieces;
    }

    /**
     * 导出为与导入同构的草稿（ADR-0039）：管理员可以「下载 → 修改 → 回传」。
     * 正文字段由该章节的切片按 ordinal 拼回。
     */
    @Transactional(readOnly = true)
    public LearnTextbookDraft export(UUID id) {
        LearnTextbookDetailView detail = detail(id);
        List<LearnTextbookImportRequest.Chapter> chapters =
                TextbookTreeBuilder.nest(detail.chapters(), repository.chunkContents(id));
        return new LearnTextbookDraft(
                new LearnTextbookImportRequest.Textbook(
                        detail.subject(), detail.grade(), detail.publisher(), detail.edition(), detail.title()),
                chapters,
                List.of());
    }

    /** 供检索服务按学科/年级召回；返回章节树里的全部知识点 id 便于校验。 */
    @Transactional(readOnly = true)
    public List<LearnChapterView> chaptersOf(UUID textbookId) {
        return repository.chapters(textbookId);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip();
    }
}
