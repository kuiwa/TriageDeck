package com.triagedeck.learn.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.triagedeck.learn.api.ExamDocument;
import com.triagedeck.learn.api.LearnAnnotationView;

/**
 * 错题判定（ADR-0091 / 阶段 3）：把结构化小题与图片上的标注按几何重叠绑定，
 * 自动判定（AI 判定/手工标注）优先，随后应用人工改判覆盖层（statusOverrides）。
 * 覆盖层只影响判定，不改写 OCR 原文，清空覆盖后可恢复自动结果。
 */
final class ExamQuestionStatusResolver {

    private static final double BIND_THRESHOLD = 0.3;

    private ExamQuestionStatusResolver() {
    }

    static ExamDocument apply(ExamDocument document, List<LearnAnnotationView> annotations) {
        if (document == null) {
            return null;
        }
        List<LearnAnnotationView> active = new ArrayList<>();
        if (annotations != null) {
            for (LearnAnnotationView annotation : annotations) {
                if (annotation == null || annotation.mergedInto() != null
                        || "DELETED".equals(annotation.status())) {
                    continue;
                }
                active.add(annotation);
            }
        }
        Map<Integer, UUID> imageByOrdinal = new HashMap<>();
        if (document.pages() != null) {
            for (ExamDocument.ExamPage page : document.pages()) {
                imageByOrdinal.put(page.ordinal(), page.imageId());
            }
        }
        Map<UUID, ExamDocument.QuestionStatusOverride> overrides = new LinkedHashMap<>();
        if (document.statusOverrides() != null) {
            for (ExamDocument.QuestionStatusOverride override : document.statusOverrides()) {
                overrides.put(override.questionId(), override);
            }
        }
        Map<UUID, Map<UUID, QuestionBounds>> boundsByImage = new LinkedHashMap<>();
        for (ExamDocument.ExamPage page : document.pages() == null
                ? List.<ExamDocument.ExamPage>of() : document.pages()) {
            for (ExamDocument.ExamSection section : page.sections() == null
                    ? List.<ExamDocument.ExamSection>of() : page.sections()) {
                for (ExamDocument.ExamQuestion question : section.questions() == null
                        ? List.<ExamDocument.ExamQuestion>of() : section.questions()) {
                    if (question.id() == null) {
                        continue;
                    }
                    QuestionBounds bounds = boundsOf(question);
                    if (bounds == null) {
                        continue;
                    }
                    UUID targetImage = question.pageOrdinal() > 0
                            ? imageByOrdinal.getOrDefault(question.pageOrdinal(), page.imageId())
                            : page.imageId();
                    boundsByImage.computeIfAbsent(targetImage, key -> new LinkedHashMap<>())
                            .put(question.id(), bounds);
                }
            }
        }
        Map<UUID, List<LearnAnnotationView>> linked = new LinkedHashMap<>();
        for (LearnAnnotationView annotation : active) {
            Map<UUID, QuestionBounds> questions = boundsByImage.get(annotation.imageId());
            if (questions == null || questions.isEmpty()) {
                continue;
            }
            UUID bestQuestion = null;
            double bestScore = 0;
            for (Map.Entry<UUID, QuestionBounds> entry : questions.entrySet()) {
                double score = score(annotation, entry.getValue());
                if (score > bestScore) {
                    bestScore = score;
                    bestQuestion = entry.getKey();
                }
            }
            if (bestQuestion != null && bestScore >= BIND_THRESHOLD) {
                linked.computeIfAbsent(bestQuestion, key -> new ArrayList<>()).add(annotation);
            }
        }
        List<ExamDocument.ExamPage> pages = new ArrayList<>();
        for (ExamDocument.ExamPage page : document.pages() == null
                ? List.<ExamDocument.ExamPage>of() : document.pages()) {
            List<ExamDocument.ExamSection> sections = new ArrayList<>();
            for (ExamDocument.ExamSection section : page.sections() == null
                    ? List.<ExamDocument.ExamSection>of() : page.sections()) {
                List<ExamDocument.ExamQuestion> questions = new ArrayList<>();
                for (ExamDocument.ExamQuestion question : section.questions() == null
                        ? List.<ExamDocument.ExamQuestion>of() : section.questions()) {
                    AutoStatus auto = autoStatus(linked.get(question.id()));
                    ExamDocument.QuestionStatusOverride override = overrides.get(question.id());
                    if (override != null && override.status() != null && !override.status().isBlank()) {
                        questions.add(question.withStatus(override.status(), "OVERRIDE"));
                    } else if (auto != null) {
                        questions.add(question.withStatus(auto.status(), auto.source()));
                    } else {
                        questions.add(question.withStatus(null, null));
                    }
                }
                sections.add(new ExamDocument.ExamSection(section.id(), section.title(),
                        section.kind(), section.partTitle(), section.pageStart(), section.pageEnd(),
                        section.shared(), questions));
            }
            pages.add(new ExamDocument.ExamPage(page.imageId(), page.ordinal(), page.fileName(),
                    page.decorations(), page.intro(), sections));
        }
        return new ExamDocument(document.version(), pages, document.removedIds(),
                document.statusOverrides(), document.handwritingRestoredIds());
    }

    private static AutoStatus autoStatus(List<LearnAnnotationView> linked) {
        if (linked == null || linked.isEmpty()) {
            return null;
        }
        boolean anyWrong = false;
        boolean manualWrong = false;
        boolean manualCorrect = false;
        boolean anyUnsure = false;
        boolean manualAny = false;
        boolean modelAny = false;
        for (LearnAnnotationView annotation : linked) {
            String status = annotation.status();
            boolean manual = "MANUAL".equals(annotation.source());
            if ("WRONG".equals(status)) {
                anyWrong = true;
                if (manual) {
                    manualWrong = true;
                }
            } else if ("UNSURE".equals(status)) {
                anyUnsure = true;
            } else if ("CORRECT".equals(status) && manual) {
                manualCorrect = true;
            }
            if (manual) {
                manualAny = true;
            } else if ("MODEL".equals(annotation.source())) {
                modelAny = true;
            }
        }
        if (manualCorrect && !manualWrong) {
            return new AutoStatus("CORRECT", "MANUAL");
        }
        if (anyWrong) {
            return new AutoStatus("WRONG", manualWrong ? "MANUAL" : (modelAny ? "MODEL" : null));
        }
        if (anyUnsure) {
            return new AutoStatus("UNSURE", manualAny ? "MANUAL" : (modelAny ? "MODEL" : null));
        }
        // 只有 CORRECT 标注时视为已判定正确（仍可由人工覆盖层改判）
        return new AutoStatus("CORRECT", manualAny ? "MANUAL" : (modelAny ? "MODEL" : null));
    }

    private static QuestionBounds boundsOf(ExamDocument.ExamQuestion question) {
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        boolean found = false;
        for (ExamDocument.ExamBlock block : question.blocks() == null
                ? List.<ExamDocument.ExamBlock>of() : question.blocks()) {
            if (block.w() <= 0 || block.h() <= 0) {
                continue;
            }
            minX = Math.min(minX, block.x());
            minY = Math.min(minY, block.y());
            maxX = Math.max(maxX, block.x() + block.w());
            maxY = Math.max(maxY, block.y() + block.h());
            found = true;
        }
        if (!found) {
            return null;
        }
        return new QuestionBounds(minX, minY, maxX, maxY);
    }

    private static double score(LearnAnnotationView annotation, QuestionBounds question) {
        double ax1 = annotation.x();
        double ay1 = annotation.y();
        double ax2 = annotation.x() + annotation.w();
        double ay2 = annotation.y() + annotation.h();
        double annotationArea = Math.max(0, annotation.w() * annotation.h());
        if (annotationArea <= 0) {
            return 0;
        }
        double ix1 = Math.max(ax1, question.minX());
        double iy1 = Math.max(ay1, question.minY());
        double ix2 = Math.min(ax2, question.maxX());
        double iy2 = Math.min(ay2, question.maxY());
        double overlap = Math.max(0, ix2 - ix1) * Math.max(0, iy2 - iy1);
        double ratio = overlap / annotationArea;
        double centerX = (ax1 + ax2) / 2.0;
        double centerY = (ay1 + ay2) / 2.0;
        boolean centerInside = centerX >= question.minX() - 0.01
                && centerX <= question.maxX() + 0.01
                && centerY >= question.minY() - 0.01
                && centerY <= question.maxY() + 0.01;
        return Math.max(ratio, centerInside ? 0.35 : 0);
    }

    private record AutoStatus(String status, String source) {
    }

    private record QuestionBounds(double minX, double minY, double maxX, double maxY) {
    }
}
