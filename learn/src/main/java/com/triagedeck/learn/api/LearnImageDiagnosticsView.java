package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

/**
 * 单张图片的识别管线诊断（ADR-0054，任务 #80）：
 * 保留 OCR 原始文本、各阶段计数与坐标框，用于逐层排查问题。
 */
public record LearnImageDiagnosticsView(
        UUID imageId,
        int ordinal,
        String fileName,
        String pipelineNote,
        int markerCount,
        int ocrBlockCount,
        int droppedCount,
        int ocrGroupCount,
        int candidateCount,
        int redClusterCount,
        List<DiagnosticsBox> ocrBlocks,
        List<DiagnosticsBox> redClusters,
        String rawText) {

    public record DiagnosticsBox(double x, double y, double w, double h, String text) {
    }
}
