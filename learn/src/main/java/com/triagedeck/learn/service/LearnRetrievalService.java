package com.triagedeck.learn.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnRetrievalCandidate;
import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.repo.LearnTextbookRepository;

import org.springframework.stereotype.Service;

/**
 * 教材知识库检索（RAG 的召回层）。
 *
 * <p>召回只用数据库能力：{@code pg_trgm} 相似度 + 关键词命中加权，再交给模型在候选内做重排/定位。
 * 这样不需要 pgvector，也不改变现有 Postgres 镜像与依赖（ADR-0037 §2）。</p>
 */
@Service
public class LearnRetrievalService {

    private final LearnTextbookRepository repository;
    private final LearnProperties properties;

    public LearnRetrievalService(LearnTextbookRepository repository, LearnProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    public List<LearnRetrievalCandidate> recall(String query, String subject, String grade) {
        return repository.recall(query, subject, grade, properties.getRecallLimit());
    }

    /**
     * 取最相似的一个候选，但低于 {@code app.learn.recall-min-score} 时返回空。
     *
     * <p>此前是「永远返回第一名」：教材没覆盖的错题也会被硬挂到一个章节上，
     * 总结里就会出现完全无关的定位（ADR-0045 §6）。</p>
     */
    public Optional<LearnRetrievalCandidate> best(String query, String subject, String grade) {
        return recall(query, subject, grade).stream()
                .filter(candidate -> candidate.score() >= properties.getRecallMinScore())
                .findFirst();
    }

    /**
     * 在指定教材（可选单元前缀）内取最相似候选，低于阈值返回空（ADR-0052 #68b）。
     * 用于把自动章节关联限制在当前任务的教材与单元里。
     */
    public Optional<LearnRetrievalCandidate> bestScoped(String query, String subject, String grade,
                                                       UUID textbookId, String unitPrefix) {
        List<LearnRetrievalCandidate> candidates = textbookId == null
                ? recall(query, subject, grade)
                : repository.recallScoped(query, textbookId, unitPrefix, properties.getRecallLimit());
        return candidates.stream()
                .filter(candidate -> candidate.score() >= properties.getRecallMinScore())
                .findFirst();
    }

    /** 把候选整理成提示词里的编号清单；模型只允许引用这些编号。 */
    public String renderCandidates(List<LearnRetrievalCandidate> candidates) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < candidates.size(); i++) {
            LearnRetrievalCandidate candidate = candidates.get(i);
            sb.append('[').append(i + 1).append("] 章节：").append(candidate.chapterPath());
            if (candidate.pageFrom() != null) {
                sb.append("（第 ").append(candidate.pageFrom());
                if (candidate.pageTo() != null && !candidate.pageTo().equals(candidate.pageFrom())) {
                    sb.append('–').append(candidate.pageTo());
                }
                sb.append(" 页）");
            }
            if (candidate.knowledgePointName() != null && !candidate.knowledgePointName().isBlank()) {
                sb.append("；知识点：").append(candidate.knowledgePointName());
            }
            sb.append("；教材片段：").append(abbreviate(candidate.content(), 300)).append('\n');
        }
        return sb.toString();
    }

    private static String abbreviate(String value, int max) {
        if (value == null) {
            return "";
        }
        String flat = value.replace('\n', ' ');
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }
}
