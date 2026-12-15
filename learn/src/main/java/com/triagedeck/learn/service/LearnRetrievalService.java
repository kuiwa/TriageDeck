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
        List<String> keywords = extractKeywords(label, stem);
        String query = queries.isEmpty() ? "" : queries.get(0);
        if (!keywords.isEmpty()) {
            if (textbookId != null && unitPrefix != null && !unitPrefix.isBlank()) {
                Optional<LearnRetrievalCandidate> hit = keywordPick(repository.recallByKeywords(
                        textbookId, unitPrefix, query, keywords, properties.getRecallLimit()));
                if (hit.isPresent()) {
                    return hit;
                }
            }
            if (textbookId != null) {
                Optional<LearnRetrievalCandidate> hit = keywordPick(repository.recallByKeywords(
                        textbookId, "", query, keywords, properties.getRecallLimit()));
                if (hit.isPresent()) {
                    return hit;
                }
            }
            Optional<LearnRetrievalCandidate> globalHit = keywordPick(repository.recallByKeywords(
                    subject == null ? "" : subject, grade == null ? "" : grade, query, keywords,
                    properties.getRecallLimit()));
            if (globalHit.isPresent()) {
                return globalHit;
            }
        }
        for (String candidateQuery : queries) {
            Optional<LearnRetrievalCandidate> hit = pick(candidateQuery, subject, grade, textbookId, unitPrefix);
            if (hit.isPresent()) {
                return hit;
            }
            if (textbookId != null && unitPrefix != null && !unitPrefix.isBlank()) {
                hit = pick(candidateQuery, subject, grade, textbookId, "");
                if (hit.isPresent()) {
                    return hit;
                }
            }
            hit = best(candidateQuery, subject, grade);
            if (hit.isPresent()) {
                return hit;
            }
        }
        return Optional.empty();
    }

    private static Optional<LearnRetrievalCandidate> keywordPick(List<LearnRetrievalCandidate> candidates) {
        return candidates.stream()
                .filter(candidate -> candidate.score() >= 1.0)
                .findFirst();
    }

    /**
     * 从 label / stem 提取用于关键词召回的中英文片段（ADR-0058 #95）：去掉题号与常见题干停用词，
     * 中文生成 2–4 字片段，英文取长度≥3 的单词；按 label 优先排序，最多 12 个。
     */
    static List<String> extractKeywords(String label, String stem) {
        java.util.LinkedHashSet<String> ordered = new java.util.LinkedHashSet<>();
        addKeywords(ordered, label, 10);
        addKeywords(ordered, stem, 24);
        return ordered.stream().limit(24).toList();
    }

    private static void addKeywords(java.util.Set<String> out, String text, int max) {
        if (text == null || text.isBlank()) {
            return;
        }
        String cleaned = text.replaceAll("^\\s*\\d+\\s*[.、．)）]\\s*", " ");
        for (String segment : cleaned.split("[\\s，。、；：:（）()\\[\\]“”\"'《》？！?!,.;/\\\\|_\\-—…]+")) {
            String seg = segment.strip();
            if (seg.isEmpty()) {
                continue;
            }
            int added = 0;
            if (seg.matches(".*[A-Za-z].*")) {
                for (String word : seg.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9']+")) {
                    if (word.length() >= 3 && !EN_STOP.contains(word)) {
                        if (out.add(word)) {
                            added++;
                        }
                        if (added >= max) {
                            return;
                        }
                    }
                }
            }
            if (seg.matches(".*[\\u4e00-\\u9fa5].*")) {
                if (seg.length() <= 12 && seg.length() >= 2 && !ZH_STOP.contains(seg)
                        && out.add(seg)) {
                    added++;
                }
                // 先短后长：2/3 字片段更容易命中章节/知识点名（如「古诗文名句默写」→「古诗」）
                for (int n = 2; n <= 4 && added < max; n++) {
                    for (int i = 0; i + n <= seg.length() && added < max; i++) {
                        String gram = seg.substring(i, i + n);
                        if (gram.matches("[\\u4e00-\\u9fa5]{" + n + "}")
                                && !ZH_STOP.contains(gram) && !containsFunctionChar(gram)
                                && out.add(gram)) {
                            added++;
                        }
                    }
                }
            }
            if (added >= max) {
                return;
            }
        }
    }

    private static boolean containsFunctionChar(String gram) {
        for (int i = 0; i < gram.length(); i++) {
            if ("的了是在有和与中为对把被这那个一不也都就而及其之无".indexOf(gram.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static final java.util.Set<String> ZH_STOP = java.util.Set.of(
            "下列", "下面", "一项", "正确", "错误", "有误", "没有", "关于", "说法", "选项", "括号",
            "横线", "句子", "文段", "回答", "问题", "选出", "根据", "内容", "结合", "文章", "要求",
            "小题", "每小题", "分值", "题目", "下列各", "一项是", "的是", "中的", "一个", "我们",
            "可以", "这个", "那个", "以及", "或者", "因为", "所以", "但是", "如果", "那么", "已经",
            "有误的", "语病的一项是", "的一项是", "没有语病", "画横线", "横线的", "的句子");

    private static final java.util.Set<String> EN_STOP = java.util.Set.of(
            "the", "and", "for", "with", "that", "this", "are", "was", "you", "your", "his", "her",
            "not", "but", "from", "have", "has", "had", "will", "can", "what", "which", "who", "how",
            "she", "they", "them", "there", "here", "about", "into", "than", "then", "when", "where",
            "why", "does", "did", "all", "one", "two", "three", "four", "five", "its", "it's");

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
