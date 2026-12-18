package com.triagedeck.learn.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.triagedeck.learn.api.ExamDocument;
import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.repo.LearnExamRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 结构化试卷文档与 OCR 图片裁剪资产的服务（ADR-0082 / 任务 159）。 */
@Service
public class LearnExamService {

    private static final Logger log = LoggerFactory.getLogger(LearnExamService.class);

    private final LearnExamRepository examRepository;
    private final LearnUploadStore uploadStore;
    private final LearnImageCropper imageCropper;
    private final ObjectMapper objectMapper;

    public LearnExamService(LearnExamRepository examRepository, LearnUploadStore uploadStore,
                            LearnImageCropper imageCropper, ObjectMapper objectMapper) {
        this.examRepository = examRepository;
        this.uploadStore = uploadStore;
        this.imageCropper = imageCropper;
        this.objectMapper = objectMapper;
    }

    /** 分析单页后重建该页的图片资产与结构化文档；失败不阻断主识别流程。 */
    public void rebuildImageDocument(UUID taskId, UUID imageId, int ordinal, String fileName,
                                     byte[] preparedImage, List<OcrMarkupParser.Block> blocks) {
        try {
            deleteImageAssets(taskId, imageId);
            Map<String, UUID> assetIds = new LinkedHashMap<>();
            Instant now = Instant.now();
            if (blocks != null && preparedImage != null) {
                for (OcrMarkupParser.Block block : blocks) {
                    if (!"image".equalsIgnoreCase(block.type())) {
                        continue;
                    }
                    Optional<byte[]> crop = imageCropper.crop(preparedImage, block.x(), block.y(),
                            block.w(), block.h());
                    if (crop.isEmpty()) {
                        log.warn("action=learn_exam_asset_crop_empty taskId={} imageId={} x={} y={}",
                                taskId, imageId, block.x(), block.y());
                        continue;
                    }
                    UUID assetId = UUID.randomUUID();
                    String relative = uploadStore.saveAsset(taskId, imageId, assetId, crop.get());
                    examRepository.insertAsset(assetId, taskId, imageId, relative, block.x(), block.y(),
                            block.w(), block.h(), captionFor(block, blocks), now);
                    assetIds.put(ExamStructureBuilder.blockKey(block), assetId);
                }
            }
            ExamDocument document = ExamStructureBuilder.build(imageId, ordinal,
                    fileName == null ? "" : fileName, blocks == null ? List.of() : blocks, assetIds);
            examRepository.saveDocument(taskId, imageId, objectMapper.writeValueAsString(document), now);
        } catch (Exception e) {
            log.warn("action=learn_exam_document_failed taskId={} imageId={} reason={}",
                    taskId, imageId, e.getClass().getSimpleName());
        }
    }

    /** 读取任务的结构化试卷（按页序合并）；没有文档返回空页列表。 */
    public ExamDocument loadDocument(UUID taskId) {
        List<ExamDocument.ExamPage> pages = new ArrayList<>();
        LinkedHashSet<UUID> removed = new LinkedHashSet<>();
        Map<UUID, ExamDocument.QuestionStatusOverride> overrides = new LinkedHashMap<>();
        LinkedHashSet<UUID> restored = new LinkedHashSet<>();
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                if (doc.pages() != null) {
                    pages.addAll(doc.pages());
                }
                removed.addAll(doc.removedIds());
                if (doc.statusOverrides() != null) {
                    for (ExamDocument.QuestionStatusOverride override : doc.statusOverrides()) {
                        overrides.put(override.questionId(), override);
                    }
                }
                if (doc.handwritingRestoredIds() != null) {
                    restored.addAll(doc.handwritingRestoredIds());
                }
            } catch (Exception e) {
                log.warn("action=learn_exam_document_parse_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        List<ExamDocument.ExamPage> merged = ExamSectionNormalizer.normalize(
                ExamDocumentMerger.merge(pages));
        List<ExamDocument.ExamPage> withIds = ExamDocumentIds.assignIds(
                new ExamDocument(ExamDocument.CURRENT_VERSION, merged)).pages();
        List<ExamDocument.ExamPage> cleaned = ExamHandwritingCleaner.apply(withIds, restored);
        return ExamDocumentIds.assignIds(new ExamDocument(ExamDocument.CURRENT_VERSION,
                cleaned, List.copyOf(removed), List.copyOf(overrides.values()), List.copyOf(restored)));
    }

    /**
     * 移除/恢复全题集中的题目或块（ADR-0085）：只更新文档 JSON 中的 removedIds，
     * 不删除任何题目原文，可随时恢复。
     */
    public ExamDocument setRemoved(UUID taskId, UUID targetId, boolean removed) {
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                if (!containsTarget(doc, targetId)) {
                    continue;
                }
                LinkedHashSet<UUID> next = new LinkedHashSet<>(doc.removedIds());
                if (removed) {
                    next.add(targetId);
                } else {
                    next.remove(targetId);
                }
                ExamDocument updated = new ExamDocument(doc.version(), doc.pages(), List.copyOf(next),
                        doc.statusOverrides(), doc.handwritingRestoredIds());
                examRepository.saveDocument(taskId, row.imageId(),
                        objectMapper.writeValueAsString(updated), Instant.now());
                return loadDocument(taskId);
            } catch (Exception e) {
                log.warn("action=learn_exam_document_update_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        throw new IllegalArgumentException("exam target not found: " + targetId);
    }

    /**
     * 保留/恢复单个块的去手写文本（ADR-0095）：restore=true 表示该块在去手写模式下仍显示原文。
     * 只写入 document_json.handwritingRestoredIds，不修改 OCR 原文。
     */
    public ExamDocument setHandwritingRestored(UUID taskId, UUID blockId, boolean restore) {
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                if (!containsBlock(doc, blockId)) {
                    continue;
                }
                LinkedHashSet<UUID> next = new LinkedHashSet<>(doc.handwritingRestoredIds() == null
                        ? List.of() : doc.handwritingRestoredIds());
                if (restore) {
                    next.add(blockId);
                } else {
                    next.remove(blockId);
                }
                ExamDocument updated = new ExamDocument(doc.version(), doc.pages(), doc.removedIds(),
                        doc.statusOverrides(), List.copyOf(next));
                examRepository.saveDocument(taskId, row.imageId(),
                        objectMapper.writeValueAsString(updated), Instant.now());
                return loadDocument(taskId);
            } catch (Exception e) {
                log.warn("action=learn_exam_handwriting_update_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        throw new IllegalArgumentException("exam block not found: " + blockId);
    }

    private static boolean containsBlock(ExamDocument doc, UUID blockId) {
        if (doc.pages() == null) {
            return false;
        }
        for (ExamDocument.ExamPage page : doc.pages()) {
            if (blocksContain(page.decorations(), blockId) || blocksContain(page.intro(), blockId)) {
                return true;
            }
            if (page.sections() == null) {
                continue;
            }
            for (ExamDocument.ExamSection section : page.sections()) {
                if (blocksContain(section.shared(), blockId)) {
                    return true;
                }
                for (ExamDocument.ExamQuestion question : section.questions()) {
                    if (blocksContain(question.blocks(), blockId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 编辑单个内容块（文字/图片并排/移动/还原原文），保留原文以支持还原（ADR-0089）。 */
    public ExamDocument updateBlock(UUID taskId, UUID blockId, String text, Boolean inline,
                                    String move, Boolean restore) {
        if (move != null && !move.isBlank() && !"up".equals(move) && !"down".equals(move)) {
            throw new IllegalArgumentException("invalid move direction");
        }
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                BlockMutation mutation = new BlockMutation(blockId, text, inline, move, restore);
                MutationResult result = mutateDocument(doc, mutation);
                if (!result.found()) {
                    continue;
                }
                examRepository.saveDocument(taskId, row.imageId(),
                        objectMapper.writeValueAsString(result.document()), Instant.now());
                return loadDocument(taskId);
            } catch (Exception e) {
                log.warn("action=learn_exam_block_update_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        throw new IllegalArgumentException("exam block not found: " + blockId);
    }

    /** 向大题资料或小题追加文字块（ADR-0089）。 */
    public ExamDocument addBlock(UUID taskId, UUID containerId, UUID afterBlockId, String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("text is required");
        }
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                Optional<ExamDocument> next = addBlockToDocument(doc, containerId, afterBlockId, value);
                if (next.isEmpty()) {
                    continue;
                }
                examRepository.saveDocument(taskId, row.imageId(),
                        objectMapper.writeValueAsString(next.get()), Instant.now());
                return loadDocument(taskId);
            } catch (Exception e) {
                log.warn("action=learn_exam_block_add_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        throw new IllegalArgumentException("exam container not found: " + containerId);
    }

    private record BlockMutation(UUID blockId, String text, Boolean inline, String move,
                                 Boolean restore) {
    }

    private record MutationResult(ExamDocument document, boolean found) {
    }

    private static MutationResult mutateDocument(ExamDocument doc, BlockMutation mutation) {
        List<ExamDocument.ExamPage> pages = new ArrayList<>();
        boolean found = false;
        for (ExamDocument.ExamPage page : doc.pages()) {
            ListUpdate decorations = applyToList(page.decorations(), mutation);
            ListUpdate intro = applyToList(page.intro(), mutation);
            List<ExamDocument.ExamSection> sections = new ArrayList<>();
            boolean pageFound = decorations.found() || intro.found();
            for (ExamDocument.ExamSection section : page.sections()) {
                ListUpdate shared = applyToList(section.shared(), mutation);
                List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
                boolean sectionFound = shared.found();
                for (ExamDocument.ExamQuestion question : section.questions()) {
                    ListUpdate blocks = applyToList(question.blocks(), mutation);
                    sectionFound = sectionFound || blocks.found();
                    questions.add(new ExamDocument.ExamQuestion(question.id(), question.number(),
                            blocks.found() ? blocks.blocks() : question.blocks(),
                            question.pageOrdinal(), question.status(), question.statusSource()));
                }
                if (sectionFound) {
                    pageFound = true;
                }
                sections.add(new ExamDocument.ExamSection(section.id(), section.title(),
                        section.kind(), section.partTitle(), section.pageStart(), section.pageEnd(),
                        shared.found() ? shared.blocks() : section.shared(), questions));
            }
            if (pageFound) {
                found = true;
            }
            pages.add(new ExamDocument.ExamPage(page.imageId(), page.ordinal(), page.fileName(),
                    decorations.found() ? decorations.blocks() : page.decorations(),
                    intro.found() ? intro.blocks() : page.intro(), sections));
        }
        return new MutationResult(new ExamDocument(doc.version(), pages, doc.removedIds(),
                doc.statusOverrides(), doc.handwritingRestoredIds()), found);
    }

    private record ListUpdate(List<ExamDocument.ExamBlock> blocks, boolean found) {
    }

    private static ListUpdate applyToList(List<ExamDocument.ExamBlock> blocks, BlockMutation mutation) {
        if (blocks == null) {
            return new ListUpdate(List.of(), false);
        }
        int index = -1;
        for (int i = 0; i < blocks.size(); i++) {
            if (mutation.blockId().equals(blocks.get(i).id())) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return new ListUpdate(blocks, false);
        }
        List<ExamDocument.ExamBlock> copy = new ArrayList<>(blocks);
        ExamDocument.ExamBlock block = copy.get(index);
        boolean restore = Boolean.TRUE.equals(mutation.restore());
        String nextText = block.text();
        String nextOriginal = block.originalText();
        boolean nextInline = block.inline();
        if (restore) {
            if (nextOriginal != null) {
                nextText = nextOriginal;
                nextOriginal = null;
            }
            nextInline = false;
        } else {
            if (mutation.text() != null) {
                String text = mutation.text().strip();
                if (!text.equals(nextText)) {
                    if (nextOriginal == null) {
                        nextOriginal = nextText;
                    }
                    nextText = text;
                }
            }
            if (mutation.inline() != null) {
                nextInline = mutation.inline();
            }
        }
        ExamDocument.ExamBlock updated = new ExamDocument.ExamBlock(block.id(), block.kind(),
                block.type(), nextText, block.x(), block.y(), block.w(), block.h(),
                block.assetId(), nextOriginal, nextInline);
        copy.set(index, updated);
        String move = mutation.move();
        if (move != null && !move.isBlank()) {
            int target = "up".equals(move) ? index - 1 : index + 1;
            if (target >= 0 && target < copy.size()) {
                copy.set(index, copy.get(target));
                copy.set(target, updated);
            }
        }
        return new ListUpdate(List.copyOf(copy), true);
    }

    private static Optional<ExamDocument> addBlockToDocument(ExamDocument doc, UUID containerId,
                                                              UUID afterBlockId, String text) {
        List<ExamDocument.ExamPage> pages = new ArrayList<>();
        boolean found = false;
        for (ExamDocument.ExamPage page : doc.pages()) {
            List<ExamDocument.ExamSection> sections = new ArrayList<>();
            for (ExamDocument.ExamSection section : page.sections()) {
                boolean sectionMatch = containerId.equals(section.id());
                List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
                for (ExamDocument.ExamQuestion question : section.questions()) {
                    boolean questionMatch = containerId.equals(question.id());
                    if (questionMatch) {
                        questions.add(new ExamDocument.ExamQuestion(question.id(), question.number(),
                                insertBlock(question.blocks(), afterBlockId, text),
                                question.pageOrdinal(), question.status(), question.statusSource()));
                        found = true;
                    } else {
                        questions.add(question);
                    }
                }
                if (sectionMatch) {
                    sections.add(new ExamDocument.ExamSection(section.id(), section.title(),
                            section.kind(), section.partTitle(), section.pageStart(), section.pageEnd(),
                            insertBlock(section.shared(), afterBlockId, text), questions));
                    found = true;
                } else {
                    sections.add(new ExamDocument.ExamSection(section.id(), section.title(),
                            section.kind(), section.partTitle(), section.pageStart(), section.pageEnd(),
                            section.shared(), questions));
                }
            }
            pages.add(new ExamDocument.ExamPage(page.imageId(), page.ordinal(), page.fileName(),
                    page.decorations(), page.intro(), sections));
        }
        if (!found) {
            return Optional.empty();
        }
        return Optional.of(new ExamDocument(doc.version(), pages, doc.removedIds(),
                doc.statusOverrides(), doc.handwritingRestoredIds()));
    }

    private static List<ExamDocument.ExamBlock> insertBlock(List<ExamDocument.ExamBlock> blocks,
                                                             UUID afterBlockId, String text) {
        List<ExamDocument.ExamBlock> copy = new ArrayList<>(blocks);
        int insertAt = copy.size();
        if (afterBlockId != null) {
            for (int i = 0; i < copy.size(); i++) {
                if (afterBlockId.equals(copy.get(i).id())) {
                    insertAt = i + 1;
                    break;
                }
            }
        }
        copy.add(insertAt, new ExamDocument.ExamBlock(UUID.randomUUID(), "text", "text", text,
                0, 0, 0, 0, null, null, false));
        return List.copyOf(copy);
    }

    /** 读取时派生每道小题的错题判定（AI 判定/手工标注 + 人工覆盖层，ADR-0091）。 */
    public ExamDocument applyQuestionStatuses(ExamDocument document, List<LearnAnnotationView> annotations) {
        return ExamQuestionStatusResolver.apply(document, annotations);
    }

    /** 人工改判题目错题状态（WRONG/CORRECT/UNSURE 或空/AUTO 清除覆盖恢复自动，ADR-0091）。 */
    public ExamDocument setQuestionStatus(UUID taskId, UUID questionId, String status) {
        String normalized = status == null ? "" : status.strip().toUpperCase(java.util.Locale.ROOT);
        if ("AUTO".equals(normalized)) {
            normalized = "";
        }
        if (!normalized.isEmpty() && !"WRONG".equals(normalized)
                && !"CORRECT".equals(normalized) && !"UNSURE".equals(normalized)) {
            throw new IllegalArgumentException("invalid question status");
        }
        for (LearnExamRepository.DocumentRow row : examRepository.findDocuments(taskId)) {
            try {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(row.documentJson(), ExamDocument.class));
                if (!containsQuestion(doc, questionId)) {
                    continue;
                }
                Map<UUID, ExamDocument.QuestionStatusOverride> overrides = new LinkedHashMap<>();
                if (doc.statusOverrides() != null) {
                    for (ExamDocument.QuestionStatusOverride override : doc.statusOverrides()) {
                        overrides.put(override.questionId(), override);
                    }
                }
                if (normalized.isEmpty()) {
                    overrides.remove(questionId);
                } else {
                    overrides.put(questionId, new ExamDocument.QuestionStatusOverride(
                            questionId, normalized, Instant.now().toString()));
                }
                ExamDocument updated = new ExamDocument(doc.version(), doc.pages(), doc.removedIds(),
                        List.copyOf(overrides.values()), doc.handwritingRestoredIds());
                examRepository.saveDocument(taskId, row.imageId(),
                        objectMapper.writeValueAsString(updated), Instant.now());
                return loadDocument(taskId);
            } catch (Exception e) {
                log.warn("action=learn_exam_question_status_failed taskId={} imageId={} reason={}",
                        taskId, row.imageId(), e.getClass().getSimpleName());
            }
        }
        throw new IllegalArgumentException("exam question not found: " + questionId);
    }

    private static boolean containsQuestion(ExamDocument doc, UUID questionId) {
        if (doc.pages() == null) {
            return false;
        }
        for (ExamDocument.ExamPage page : doc.pages()) {
            if (page.sections() == null) {
                continue;
            }
            for (ExamDocument.ExamSection section : page.sections()) {
                if (section.questions() == null) {
                    continue;
                }
                for (ExamDocument.ExamQuestion question : section.questions()) {
                    if (questionId.equals(question.id())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean containsTarget(ExamDocument doc, UUID targetId) {
        if (doc.removedIds().contains(targetId)) {
            return true;
        }
        if (doc.pages() == null) {
            return false;
        }
        for (ExamDocument.ExamPage page : doc.pages()) {
            if (blocksContain(page.decorations(), targetId) || blocksContain(page.intro(), targetId)) {
                return true;
            }
            if (page.sections() == null) {
                continue;
            }
            for (ExamDocument.ExamSection section : page.sections()) {
                if (targetId.equals(section.id()) || blocksContain(section.shared(), targetId)) {
                    return true;
                }
                for (ExamDocument.ExamQuestion question : section.questions()) {
                    if (targetId.equals(question.id()) || blocksContain(question.blocks(), targetId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean blocksContain(List<ExamDocument.ExamBlock> blocks, UUID targetId) {
        if (blocks == null) {
            return false;
        }
        for (ExamDocument.ExamBlock block : blocks) {
            if (targetId.equals(block.id())) {
                return true;
            }
        }
        return false;
    }

    public void deleteImageAssets(UUID taskId, UUID imageId) {
        examRepository.deleteAssetsByImage(taskId, imageId);
        examRepository.deleteDocument(taskId, imageId);
        uploadStore.deleteImageAssets(taskId, imageId);
    }

    public record AssetContent(byte[] bytes, String contentType, String fileName) {
    }

    public AssetContent openAsset(UUID taskId, UUID assetId) {
        LearnExamRepository.AssetRow asset = examRepository.findAsset(taskId, assetId)
                .orElseThrow(() -> new IllegalArgumentException("asset not found"));
        try {
            Path path = uploadStore.resolve(asset.storagePath());
            return new AssetContent(Files.readAllBytes(path), "image/jpeg", assetId + ".jpg");
        } catch (Exception e) {
            throw new IllegalArgumentException("asset unreadable", e);
        }
    }

    /** 复制任务图片时同步复制该页的裁剪资产与结构化文档（ADR-0082）。 */
    public void copyImageAssetsAndDocument(UUID sourceTaskId, UUID sourceImageId,
                                           UUID targetTaskId, UUID targetImageId,
                                           int targetOrdinal, String targetFileName) {
        try {
            Map<UUID, UUID> assetIdMap = new LinkedHashMap<>();
            Instant now = Instant.now();
            for (LearnExamRepository.AssetRow asset : examRepository.findAssetsByImage(sourceTaskId, sourceImageId)) {
                try {
                    byte[] bytes = Files.readAllBytes(uploadStore.resolve(asset.storagePath()));
                    UUID newAssetId = UUID.randomUUID();
                    String relative = uploadStore.saveAsset(targetTaskId, targetImageId, newAssetId, bytes);
                    examRepository.insertAsset(newAssetId, targetTaskId, targetImageId, relative,
                            asset.x(), asset.y(), asset.w(), asset.h(), asset.caption(), now);
                    assetIdMap.put(asset.id(), newAssetId);
                } catch (Exception e) {
                    log.warn("action=learn_exam_asset_copy_failed taskId={} assetId={} reason={}",
                            targetTaskId, asset.id(), e.getClass().getSimpleName());
                }
            }
            Optional<LearnExamRepository.DocumentRow> source = examRepository.findDocument(sourceTaskId, sourceImageId);
            if (source.isPresent()) {
                ExamDocument doc = ExamDocumentIds.assignIds(
                        objectMapper.readValue(source.get().documentJson(), ExamDocument.class));
                List<ExamDocument.ExamPage> pages = new ArrayList<>();
                for (ExamDocument.ExamPage page : doc.pages()) {
                    pages.add(new ExamDocument.ExamPage(targetImageId, targetOrdinal, targetFileName,
                            remapBlocks(page.decorations(), assetIdMap),
                            remapBlocks(page.intro(), assetIdMap),
                            remapSections(page.sections(), assetIdMap)));
                }
                examRepository.saveDocument(targetTaskId, targetImageId,
                        objectMapper.writeValueAsString(new ExamDocument(doc.version(), pages, doc.removedIds(),
                                doc.statusOverrides(), doc.handwritingRestoredIds())), now);
            }
        } catch (Exception e) {
            log.warn("action=learn_exam_document_copy_failed taskId={} imageId={} reason={}",
                    targetTaskId, targetImageId, e.getClass().getSimpleName());
        }
    }

    private static List<ExamDocument.ExamBlock> remapBlocks(List<ExamDocument.ExamBlock> blocks,
                                                            Map<UUID, UUID> assetIdMap) {
        if (blocks == null) {
            return List.of();
        }
        List<ExamDocument.ExamBlock> result = new ArrayList<>(blocks.size());
        for (ExamDocument.ExamBlock block : blocks) {
            UUID mapped = block.assetId() == null ? null : assetIdMap.get(block.assetId());
            result.add(new ExamDocument.ExamBlock(block.id(), block.kind(), block.type(), block.text(),
                    block.x(), block.y(), block.w(), block.h(), mapped,
                    block.originalText(), block.inline()));
        }
        return result;
    }

    private static List<ExamDocument.ExamSection> remapSections(List<ExamDocument.ExamSection> sections,
                                                                 Map<UUID, UUID> assetIdMap) {
        if (sections == null) {
            return List.of();
        }
        List<ExamDocument.ExamSection> result = new ArrayList<>(sections.size());
        for (ExamDocument.ExamSection section : sections) {
            List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
            for (ExamDocument.ExamQuestion question : section.questions()) {
                questions.add(new ExamDocument.ExamQuestion(question.id(), question.number(),
                        remapBlocks(question.blocks(), assetIdMap), question.pageOrdinal(),
                        question.status(), question.statusSource()));
            }
            result.add(new ExamDocument.ExamSection(section.id(), section.title(), section.kind(),
                    section.partTitle(), section.pageStart(), section.pageEnd(),
                    remapBlocks(section.shared(), assetIdMap), questions));
        }
        return result;
    }

    /** 旧任务没有保存文档时：从已存诊断 ocr_blocks_json 回建（旧数据没有图片块/类型则降级）。 */
    public void backfillDocument(UUID taskId, UUID imageId, int ordinal, String fileName,
                                 List<OcrMarkupParser.Block> blocks) {
        try {
            Instant now = Instant.now();
            ExamDocument document = ExamStructureBuilder.build(imageId, ordinal, fileName, blocks, Map.of());
            examRepository.saveDocument(taskId, imageId, objectMapper.writeValueAsString(document), now);
        } catch (Exception e) {
            log.warn("action=learn_exam_document_backfill_failed taskId={} imageId={} reason={}",
                    taskId, imageId, e.getClass().getSimpleName());
        }
    }

    public LearnExamRepository.AssetRow requireAsset(UUID taskId, UUID assetId) {
        return examRepository.findAsset(taskId, assetId)
                .orElseThrow(() -> new IllegalArgumentException("asset not found"));
    }

    private static String captionFor(OcrMarkupParser.Block image, List<OcrMarkupParser.Block> blocks) {
        String best = "";
        double bestDistance = Double.MAX_VALUE;
        double imageCenterX = image.x() + image.w() / 2.0;
        for (OcrMarkupParser.Block block : blocks) {
            if (!"image_caption".equalsIgnoreCase(block.type())
                    && !"caption".equalsIgnoreCase(block.type())) {
                continue;
            }
            String text = block.text() == null ? "" : block.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            double centerX = block.x() + block.w() / 2.0;
            if (Math.abs(centerX - imageCenterX) > Math.max(image.w(), block.w()) * 0.8) {
                continue;
            }
            double distance = Math.abs((block.y() + block.h() / 2.0)
                    - (image.y() + image.h() / 2.0));
            if (distance < bestDistance) {
                bestDistance = distance;
                best = text;
            }
        }
        return best.length() > 500 ? best.substring(0, 500) : best;
    }
}
