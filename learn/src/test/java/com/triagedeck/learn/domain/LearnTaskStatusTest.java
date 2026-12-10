package com.triagedeck.learn.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LearnTaskStatusTest {

    @Test
    void should_allow_reanalysis_only_from_pending_analyzed_or_failed() {
        assertThat(LearnTaskStatus.canAnalyze(LearnTaskStatus.PENDING)).isTrue();
        assertThat(LearnTaskStatus.canAnalyze(LearnTaskStatus.ANALYZED)).isTrue();
        assertThat(LearnTaskStatus.canAnalyze(LearnTaskStatus.FAILED)).isTrue();
        assertThat(LearnTaskStatus.canAnalyze(LearnTaskStatus.ANALYZING)).isFalse();
        assertThat(LearnTaskStatus.canAnalyze(LearnTaskStatus.SUMMARIZED)).isFalse();
    }
}
