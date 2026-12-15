package com.triagedeck.learn.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnRetrievalCandidate;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnTextbookRepository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 召回阈值（ADR-0045 §6）：相似度不够就不挂章节。 */
class LearnRetrievalServiceTest {

    @Test
    void should_return_candidate_above_threshold() {
        LearnRetrievalService service = service(0.15, 0.42);

        Optional<LearnRetrievalCandidate> best = service.best("小数乘法", "数学", "三年级");

        assertThat(best).isPresent();
        assertThat(best.orElseThrow().chapterPath()).isEqualTo("第一单元 / 1.1");
    }

    @Test
    void should_return_empty_below_threshold() {
        LearnRetrievalService service = service(0.15, 0.05);

        assertThat(service.best("完全无关的内容", "数学", "三年级")).isEmpty();
    }

    @Test
    void should_locate_with_short_stem_query_when_label_is_generic() {
        LearnProperties properties = new LearnProperties();
        properties.setRecallMinScore(0.15);
        StubRepository repository = new StubRepository(0.4);
        LearnRetrievalService service = new LearnRetrievalService(repository, properties);

        var hit = service.locate("题目", "1. 下列加点字注音有误的一项是 ( )\nA. 着落 (zhuó)", "语文", "七年级", null, "");

        assertThat(hit).isPresent();
        assertThat(repository.lastQuery).startsWith("1. 下列加点字注音有误的一项是");
    }

    @Test
    void should_render_pages_in_candidates() {
        LearnRetrievalService service = service(0.15, 0.5);

        String rendered = service.renderCandidates(List.of(new LearnRetrievalCandidate(
                UUID.randomUUID(), "第一单元 / 1.1", 12, 13, null, "小数乘法", "正文", 0.5)));

        assertThat(rendered).contains("第 12–13 页");
    }

    private static LearnRetrievalService service(double minScore, double score) {
        LearnProperties properties = new LearnProperties();
        properties.setRecallMinScore(minScore);
        return new LearnRetrievalService(new StubRepository(score), properties);
    }

    private static final class StubRepository extends LearnTextbookRepository {

        private final double score;
        private String lastQuery = "";

        StubRepository(double score) {
            super(null);
            this.score = score;
        }

        @Override
        public List<LearnRetrievalCandidate> recall(String query, String subject, String grade, int limit) {
            this.lastQuery = query;
            return List.of(new LearnRetrievalCandidate(UUID.randomUUID(), "第一单元 / 1.1",
                    12, 13, null, "小数乘法", "正文", score));
        }
    }
}
