package com.triagedeck.learn.service;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.api.LearnAnnotationView;
import com.triagedeck.learn.api.LearnTaskStatsView;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnTaskStatsTest {

    @Test
    void should_compute_tp_fn_fp_and_rates() {
        List<LearnAnnotationView> annotations = List.of(
                annotation("WRONG", "WRONG"),
                annotation("WRONG", "CORRECT"),
                annotation("WRONG", null),
                annotation("CORRECT", "WRONG"));

        LearnTaskStatsView stats = LearnTaskService.statsOf(annotations);

        assertThat(stats.tp()).isEqualTo(1);
        assertThat(stats.fn()).isEqualTo(2);
        assertThat(stats.fp()).isEqualTo(1);
        assertThat(stats.total()).isEqualTo(3);
        assertThat(stats.recall()).isEqualTo(0.333);
        assertThat(stats.precision()).isEqualTo(0.5);
        assertThat(stats.accuracy()).isEqualTo(0.333);
    }

    @Test
    void should_count_deleted_ai_annotation_as_fp() {
        List<LearnAnnotationView> annotations = List.of(
                annotation("DELETED", "WRONG"),
                annotation("WRONG", "WRONG"));

        LearnTaskStatsView stats = LearnTaskService.statsOf(annotations);

        assertThat(stats.tp()).isEqualTo(1);
        assertThat(stats.fp()).isEqualTo(1);
        assertThat(stats.total()).isEqualTo(1);
        assertThat(stats.recall()).isEqualTo(1.0);
        assertThat(stats.precision()).isEqualTo(0.5);
        assertThat(stats.accuracy()).isEqualTo(1.0);
    }

    @Test
    void should_return_zero_rates_when_empty() {
        LearnTaskStatsView stats = LearnTaskService.statsOf(List.of());

        assertThat(stats.tp()).isZero();
        assertThat(stats.fn()).isZero();
        assertThat(stats.fp()).isZero();
        assertThat(stats.total()).isZero();
        assertThat(stats.recall()).isZero();
        assertThat(stats.precision()).isZero();
        assertThat(stats.accuracy()).isZero();
    }

    private static LearnAnnotationView annotation(String status, String autoStatus) {
        return new LearnAnnotationView(UUID.randomUUID(), UUID.randomUUID(),
                0.1, 0.1, 0.2, 0.2, "题", "计算错误", "计算", status, "",
                null, null, null, null, 0.9, "MODEL", autoStatus, "");
    }
}
