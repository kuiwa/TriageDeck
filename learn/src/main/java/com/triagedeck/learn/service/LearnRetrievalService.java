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

    /** 指定教材（可选单元前缀）召回，供任务总结/自动关联复用（ADR-0056 #82/#84）。 */
    public List<LearnRetrievalCandidate> recallScoped(String query, UUID textbookId, String unitPrefix) {
        if (query == null || query.isBlank() || textbookId == null) {
            return List.of();
        }
        return repository.recallScoped(query, textbookId, unitPrefix == null ? "" : unitPrefix,
                properties.getRecallLimit());
    }

    /**
     * 自动关联章节/知识点（ADR-0056 #82）：用短查询（首行/label）而不是整段 OCR 文本，
     * 依次尝试「任务教材+单元」→「任务教材」→「同学科/年级」，低于阈值不硬挂。
     */
    public Optional<LearnRetrievalCandidate> locate(String label, String stem, String subject, String grade,
                                                    UUID textbookId, String unitPrefix) {
        List<String> queries = locateQueries(label, stem);
        if (queries.isEmpty()) {
            return Optional.empty();
        }
        for (String query : queries) {
            Optional<LearnRetrievalCandidate> hit = pick(query, subject, grade, textbookId, unitPrefix);
            if (hit.isPresent()) {
                return hit;
            }
            if (textbookId != null && unitPrefix != null && !unitPrefix.isBlank()) {
                hit = pick(query, subject, grade, textbookId, "");
                if (hit.isPresent()) {
                    return hit;
                }
            }
            hit = best(query, subject, grade);
            if (hit.isPresent()) {
                return hit;
            }
        }
        return Optional.empty();
    }

    private Optional<LearnRetrievalCandidate> pick(String query, String subject, String grade,
                                                   UUID textbookId, String unitPrefix) {
        List<LearnRetrievalCandidate> candidates = textbookId != null
                ? recallScoped(query, textbookId, unitPrefix)
                : recall(query, subject, grade);
        return candidates.stream()
                .filter(candidate -> candidate.score() >= properties.getRecallMinScore())
                .findFirst();
    }

    private static List<String> locateQueries(String label, String stem) {
        List<String> queries = new java.util.ArrayList<>();
        String cleanLabel = label == null ? "" : label.strip();
        if (!cleanLabel.isEmpty() && !isGenericLabel(cleanLabel) && cleanLabel.length() <= 120) {
            queries.add(cleanLabel);
        }
        if (stem != null && !stem.isBlank()) {
            for (String line : stem.split("\\R")) {
                String trimmed = line.strip();
                if (trimmed.length() >= 4) {
                    queries.add(trimmed.length() <= 80 ? trimmed : trimmed.substring(0, 80));
                    break;
                }
            }
            String flat = stem.replaceAll("\\s+", " ").strip();
            if (flat.length() > 80) {
                String shortStem = flat.substring(0, Math.min(120, flat.length()));
                if (queries.stream().noneMatch(shortStem::equals)) {
                    queries.add(shortStem);
                }
            } else if (!flat.isEmpty() && queries.stream().noneMatch(flat::equals)) {
                queries.add(flat);
            }
        }
        return queries.stream().distinct().toList();
    }

    private static boolean isGenericLabel(String label) {
        return "题目".equals(label) || label.startsWith("错题") || label.startsWith("疑似错题");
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
