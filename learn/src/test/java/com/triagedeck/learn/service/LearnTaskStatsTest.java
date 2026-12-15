package com.triagedeck.learn.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnTaskStatsView;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnTaskStatsTest {

    @Test
    void should_compute_mark_rate_and_false_positive_rate() {
        List<LearnAnnotationView> annotations = List.of(
                annotation("WRONG", "MODEL", 0.9),
                annotation("WRONG", "MANUAL", 1.0),
                annotation("CORRECT", "MODEL", 0.8),
                annotation("CORRECT", "MANUAL", 1.0));

        LearnTaskStatsView stats = LearnTaskService.statsOf(annotations);

        assertThat(stats.total()).isEqualTo(4);
        assertThat(stats.wrong()).isEqualTo(2);
        assertThat(stats.correct()).isEqualTo(2);
        assertThat(stats.autoWrong()).isEqualTo(1);
        assertThat(stats.manualWrong()).isEqualTo(1);
        assertThat(stats.falsePositive()).isEqualTo(1);
        assertThat(stats.markRate()).isEqualTo(0.5);
        assertThat(stats.falsePositiveRate()).isEqualTo(0.5);
        assertThat(stats.avgConfidence()).isEqualTo(0.85);
    }

    @Test
    void should_include_diagnostics_and_missed_rate() {
        var diagnostics = new com.triagedeck.learn.repo.LearnTaskRepository.DiagnosticsSummary(
                10, 9, 2, 7, 7, 3);

        LearnTaskStatsView stats = LearnTaskService.statsOf(
                List.of(annotation("WRONG", "MODEL", 0.9)), diagnostics);

        assertThat(stats.ocrMarkerCount()).isEqualTo(10);
        assertThat(stats.ocrBlockCount()).isEqualTo(9);
        assertThat(stats.ocrGroupCount()).isEqualTo(7);
        assertThat(stats.candidateCount()).isEqualTo(7);
        assertThat(stats.droppedCount()).isEqualTo(2);
        assertThat(stats.missedRate()).isEqualTo(0.222);
    }

    @Test
    void should_return_zero_rates_when_no_wrong() {
        LearnTaskStatsView stats = LearnTaskService.statsOf(List.of());

        assertThat(stats.wrong()).isZero();
        assertThat(stats.markRate()).isZero();
        assertThat(stats.falsePositiveRate()).isZero();
        assertThat(stats.avgConfidence()).isZero();
    }

    private static LearnAnnotationView annotation(String status, String source, double confidence) {
        return new LearnAnnotationView(UUID.randomUUID(), UUID.randomUUID(),
                0.1, 0.1, 0.2, 0.2, "题", "计算错误", "计算", status, "",
                null, null, null, null, confidence, source);
    }
}
