package com.triagedeck.learn.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChapterView;
import com.triagedeck.learn.api.LearnKnowledgePointView;
import com.triagedeck.learn.api.LearnLinkedChildView;
import com.triagedeck.learn.api.LearnRetrievalCandidate;
import com.triagedeck.learn.api.LearnTextbookDetailView;
import com.triagedeck.learn.api.LearnTextbookView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 教材目录 + 切片（RAG）。
 *
 * <p>召回使用 {@code pg_trgm} 的 {@code similarity()} 加关键词命中加权：官方 postgres 镜像
 * 自带该扩展，不引入 pgvector、也不新增依赖（ADR-0037 §2）。</p>
 */
@Repository
public class LearnTextbookRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public LearnTextbookRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertTextbook(UUID id, String subject, String grade, String publisher,
                               String edition, String title, String source,
                               String createdBy, Instant now) {
        jdbc.update(
                "insert into learn_textbook "
                        + "(id, subject, grade, publisher, edition, title, source, created_by, created_at) "
                        + "values (:id, :subject, :grade, :publisher, :edition, :title, :source, :createdBy, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("subject", subject)
                        .addValue("grade", grade)
                        .addValue("publisher", publisher)
                        .addValue("edition", edition)
                        .addValue("title", title)
                        .addValue("source", source)
                        .addValue("createdBy", createdBy)
                        .addValue("now", Timestamp.from(now)));
    }

    /**
     * 按 (subject, grade, publisher, edition) 精确查找；未命中时兼容旧写法（ADR-0067 #111）：
     * 年级带「上/下」→ 回退基础年级（如 七年级上 → 七年级），基础年级 → 尝试「上/下」。
     */
    public Optional<UUID> findIdByKey(String subject, String grade, String publisher, String edition) {
        Optional<UUID> exact = findIdExact(subject, grade, publisher, edition);
        if (exact.isPresent() || grade == null || grade.isBlank()) {
            return exact;
        }
        String value = grade.strip();
        String base = baseGrade(value);
        if (!base.equals(value)) {
            return findIdExact(subject, base, publisher, edition);
        }
        Optional<UUID> plus = findIdExact(subject, value + "上", publisher, edition);
        return plus.isPresent() ? plus : findIdExact(subject, value + "下", publisher, edition);
    }

    private static String baseGrade(String grade) {
        if (grade.length() > 1
                && (grade.endsWith("上") || grade.endsWith("下"))) {
            return grade.substring(0, grade.length() - 1);
        }
        return grade;
    }

    private Optional<UUID> findIdExact(String subject, String grade, String publisher, String edition) {
        List<UUID> ids = jdbc.query(
                "select id from learn_textbook "
                        + "where subject = :subject and grade = :grade "
                        + "and publisher = :publisher and edition = :edition",
                new MapSqlParameterSource()
                        .addValue("subject", subject)
                        .addValue("grade", grade)
                        .addValue("publisher", publisher)
                        .addValue("edition", edition),
                (rs, rowNum) -> rs.getObject(1, UUID.class));
        return ids.stream().findFirst();
    }

    public boolean deleteTextbook(UUID id) {
        return jdbc.update("delete from learn_textbook where id = :id",
                new MapSqlParameterSource("id", id)) > 0;
    }

    /**
     * 正在使用该教材的孩子档案（按学科/出版社/版本 + 年级兼容匹配，ADR-0069 #48）。
     * 年级兼容规则与 {@link #findIdByKey} 保持一致：七年级上/下 与 七年级 互相匹配。
     */
    public List<LearnLinkedChildView> findLinkedChildren(UUID textbookId) {
        return jdbc.query(
                "select distinct c.id as child_id, c.name as child_name, g.id as grade_id, "
                        + "  g.grade, g.subject, g.publisher, g.edition "
                        + "from learn_textbook t "
                        + "join learn_child_grade g "
                        + "  on g.subject = t.subject and g.publisher = t.publisher and g.edition = t.edition "
                        + " and (g.grade = t.grade "
                        + "      or regexp_replace(g.grade, '[上下]$', '') = t.grade "
                        + "      or regexp_replace(t.grade, '[上下]$', '') = g.grade) "
                        + "join learn_child c on c.id = g.child_id "
                        + "where t.id = :id "
                        + "order by c.name, g.grade, g.id",
                new MapSqlParameterSource("id", textbookId),
                (rs, rowNum) -> new LearnLinkedChildView(
                        rs.getObject("child_id", UUID.class),
                        rs.getString("child_name"),
                        rs.getObject("grade_id", UUID.class),
                        rs.getString("grade"),
                        rs.getString("subject"),
                        rs.getString("publisher"),
                        rs.getString("edition")));
    }

    /** 孩子档案可选的教材基础信息（不含章节/正文，ADR-0069 #118）。 */
    public List<com.triagedeck.learn.api.LearnTextbookOptionView> findTextbookOptions() {
        return jdbc.query(
                "select id, subject, grade, publisher, edition, title from learn_textbook "
                        + "order by subject, grade, title",
                new MapSqlParameterSource(),
                (rs, rowNum) -> new com.triagedeck.learn.api.LearnTextbookOptionView(
                        rs.getObject("id", UUID.class),
                        rs.getString("subject"),
                        rs.getString("grade"),
                        rs.getString("publisher"),
                        rs.getString("edition"),
                        rs.getString("title")));
    }

    public List<LearnTextbookView> findTextbooks(String subject, String grade) {
        return jdbc.query(
                "select t.id, t.subject, t.grade, t.publisher, t.edition, t.title, t.source, "
                        + "  (select count(*) from learn_textbook_chapter c where c.textbook_id = t.id) as chapters, "
                        + "  (select count(*) from learn_knowledge_point k "
                        + "     join learn_textbook_chapter c2 on c2.id = k.chapter_id "
                        + "    where c2.textbook_id = t.id) as points, "
                        + "  (select count(*) from learn_textbook_chunk ch where ch.textbook_id = t.id) as chunks "
                        + "from learn_textbook t "
                        + "where (:subject = '' or t.subject = :subject) "
                        + "  and (:grade = '' or t.grade = :grade) "
                        + "order by t.subject, t.grade, t.title",
                new MapSqlParameterSource()
                        .addValue("subject", subject == null ? "" : subject)
                        .addValue("grade", grade == null ? "" : grade),
                (rs, rowNum) -> new LearnTextbookView(
                        rs.getObject("id", UUID.class),
                        rs.getString("subject"),
                        rs.getString("grade"),
                        rs.getString("publisher"),
                        rs.getString("edition"),
                        rs.getString("title"),
                        rs.getString("source"),
                        rs.getInt("chapters"),
                        rs.getInt("points"),
                        rs.getInt("chunks")));
    }

    public Optional<LearnTextbookDetailView> findTextbook(UUID id) {
        List<LearnTextbookDetailView> rows = jdbc.query(
                "select id, subject, grade, publisher, edition, title, source "
                        + "from learn_textbook where id = :id",
                new MapSqlParameterSource("id", id),
                (rs, rowNum) -> new LearnTextbookDetailView(
                        rs.getObject("id", UUID.class),
                        rs.getString("subject"),
                        rs.getString("grade"),
                        rs.getString("publisher"),
                        rs.getString("edition"),
                        rs.getString("title"),
                        rs.getString("source"),
                        List.of()));
        return rows.stream().findFirst().map(t -> new LearnTextbookDetailView(
                t.id(), t.subject(), t.grade(), t.publisher(), t.edition(), t.title(), t.source(),
                chapters(id)));
    }

    public void insertChapter(UUID id, UUID textbookId, UUID parentId, int ordinal,
                              String title, String path, Integer pageFrom, Integer pageTo, Instant now) {
        jdbc.update(
                "insert into learn_textbook_chapter "
                        + "(id, textbook_id, parent_id, ordinal, title, path, page_from, page_to, created_at) "
                        + "values (:id, :textbookId, :parentId, :ordinal, :title, :path, "
                        + " :pageFrom, :pageTo, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("textbookId", textbookId)
                        .addValue("parentId", parentId)
                        .addValue("ordinal", ordinal)
                        .addValue("title", title)
                        .addValue("path", path)
                        .addValue("pageFrom", pageFrom)
                        .addValue("pageTo", pageTo)
                        .addValue("now", Timestamp.from(now)));
    }

    /** 章节完整正文：按切片顺序拼回；去掉入库时自动加的「章节：<path>」前缀行。 */
    private static String fullContent(String content) {
        if (content == null) {
            return "";
        }
        if (content.startsWith("章节：")) {
            int newline = content.indexOf('\n');
            return newline < 0 ? "" : content.substring(newline + 1);
        }
        return content;
    }

    /** 章节正文预览：首个切片的前 120 字；跳过自动加的「章节：…」前缀行。 */
    private static String preview(String content) {
        if (content == null) {
            return "";
        }
        String body = content;
        int newline = body.indexOf('\n');
        if (newline > 0 && body.substring(0, newline).startsWith("章节：")) {
            body = body.substring(newline + 1);
        }
        String flat = body.replaceAll("\\s+", " ").strip();
        return flat.length() <= 120 ? flat : flat.substring(0, 120);
    }

    public void insertKnowledgePoint(UUID id, UUID chapterId, String code, String name, String description) {
        jdbc.update(
                "insert into learn_knowledge_point (id, chapter_id, code, name, description) "
                        + "values (:id, :chapterId, :code, :name, :description)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("chapterId", chapterId)
                        .addValue("code", code)
                        .addValue("name", name)
                        .addValue("description", description == null ? "" : description));
    }

    public void insertChunk(UUID id, UUID textbookId, UUID chapterId, UUID knowledgePointId,
                            int ordinal, String content, int charCount) {
        jdbc.update(
                "insert into learn_textbook_chunk "
                        + "(id, textbook_id, chapter_id, knowledge_point_id, ordinal, content, char_count) "
                        + "values (:id, :textbookId, :chapterId, :knowledgePointId, :ordinal, :content, :charCount)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("textbookId", textbookId)
                        .addValue("chapterId", chapterId)
                        .addValue("knowledgePointId", knowledgePointId)
                        .addValue("ordinal", ordinal)
                        .addValue("content", content)
                        .addValue("charCount", charCount));
    }

    /** 章节 + 知识点（两级树，按 textbook 的 ordinal 展开，前端自行按 parentId 组装）。 */
    /** 教材根级章节标题（用于任务创建的单元下拉，ADR-0050 §2）。 */
    public List<String> rootChapterTitles(UUID textbookId) {
        return jdbc.query(
                "select title from learn_textbook_chapter "
                        + "where textbook_id = :textbookId and parent_id is null "
                        + "order by ordinal, id",
                new MapSqlParameterSource("textbookId", textbookId),
                (rs, rowNum) -> rs.getString("title"));
    }

    /** 按单元标题前缀找根级章节 id（任务单元默认关联，ADR-0116）。 */
    public Optional<UUID> findRootChapterIdByPrefix(UUID textbookId, String prefix) {
        if (textbookId == null || prefix == null || prefix.isBlank()) {
            return Optional.empty();
        }
        String like = prefix.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query(
                "select id from learn_textbook_chapter "
                        + "where textbook_id = :textbookId and parent_id is null and title ilike :like "
                        + "order by ordinal, id limit 1",
                new MapSqlParameterSource()
                        .addValue("textbookId", textbookId)
                        .addValue("like", like),
                (rs, rowNum) -> rs.getObject(1, UUID.class)).stream().findFirst();
    }

    public List<LearnChapterView> chapters(UUID textbookId) {
        List<LearnChapterView> flat = jdbc.query(
                "select c.id, c.parent_id, c.ordinal, c.title, c.path, c.page_from, c.page_to, "
                        + "  coalesce(agg.char_count, 0) as char_count, "
                        + "  agg.preview_source, agg.content_source "
                        + "from learn_textbook_chapter c "
                        + "left join ("
                        + "  select ch.chapter_id, sum(ch.char_count) as char_count, "
                        + "    (array_agg(ch.content order by ch.ordinal))[1] as preview_source, "
                        + "    string_agg(ch.content, E'\n' order by ch.ordinal) as content_source "
                        + "  from learn_textbook_chunk ch "
                        + "  where ch.textbook_id = :textbookId "
                        + "  group by ch.chapter_id"
                        + ") agg on agg.chapter_id = c.id "
                        + "where c.textbook_id = :textbookId order by c.ordinal, c.id",
                new MapSqlParameterSource("textbookId", textbookId),
                (rs, rowNum) -> new LearnChapterView(
                        rs.getObject("id", UUID.class),
                        rs.getObject("parent_id", UUID.class),
                        rs.getInt("ordinal"),
                        rs.getString("title"),
                        rs.getString("path"),
                        rs.getInt("char_count"),
                        preview(rs.getString("preview_source")),
                        fullContent(rs.getString("content_source")),
                        (Integer) rs.getObject("page_from"),
                        (Integer) rs.getObject("page_to"),
                        List.of()));
        return attachPointsAndSort(flat);
    }

    /** 任务标注下拉用：只取章节层级、路径与知识点，不返回整章正文（ADR-0104）。 */
    public List<LearnChapterView> chaptersLite(UUID textbookId) {
        List<LearnChapterView> flat = jdbc.query(
                "select c.id, c.parent_id, c.ordinal, c.title, c.path, c.page_from, c.page_to "
                        + "from learn_textbook_chapter c "
                        + "where c.textbook_id = :textbookId order by c.ordinal, c.id",
                new MapSqlParameterSource("textbookId", textbookId),
                (rs, rowNum) -> new LearnChapterView(
                        rs.getObject("id", UUID.class),
                        rs.getObject("parent_id", UUID.class),
                        rs.getInt("ordinal"),
                        rs.getString("title"),
                        rs.getString("path"),
                        0,
                        "",
                        "",
                        (Integer) rs.getObject("page_from"),
                        (Integer) rs.getObject("page_to"),
                        List.of()));
        return attachPointsAndSort(flat);
    }

    private List<LearnChapterView> attachPointsAndSort(List<LearnChapterView> flat) {
        if (flat.isEmpty()) {
            return flat;
        }
        List<UUID> ids = flat.stream().map(LearnChapterView::id).toList();
        List<UUID> pointChapterIds = new java.util.ArrayList<>();
        List<LearnKnowledgePointView> points = new java.util.ArrayList<>();
        jdbc.query(
                "select id, chapter_id, code, name, description from learn_knowledge_point "
                        + "where chapter_id in (:ids) order by code",
                new MapSqlParameterSource("ids", ids),
                rs -> {
                    pointChapterIds.add(rs.getObject("chapter_id", UUID.class));
                    points.add(new LearnKnowledgePointView(
                            rs.getObject("id", UUID.class),
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getString("description")));
                });
        List<LearnChapterView> result = new java.util.ArrayList<>(flat.size());
        for (LearnChapterView chapter : flat) {
            List<LearnKnowledgePointView> own = new java.util.ArrayList<>();
            for (int i = 0; i < points.size(); i++) {
                if (pointChapterIds.get(i).equals(chapter.id())) {
                    own.add(points.get(i));
                }
            }
            result.add(new LearnChapterView(chapter.id(), chapter.parentId(), chapter.ordinal(),
                    chapter.title(), chapter.path(), chapter.charCount(), chapter.preview(),
                    chapter.content(), chapter.pageFrom(), chapter.pageTo(), own));
        }
        return sortTree(result);
    }

    /**
     * 按树顺序展开：ordinal 是「同级」序号，直接 order by ordinal 会把不同父节点的子章混排，
     * 前端按数组顺序缩进显示时就乱了。这里用父引用在内存里重排（教材章节数百级，成本可忽略）。
     */
    private static List<LearnChapterView> sortTree(List<LearnChapterView> flat) {
        java.util.Map<UUID, List<LearnChapterView>> byParent = new java.util.LinkedHashMap<>();
        for (LearnChapterView chapter : flat) {
            byParent.computeIfAbsent(chapter.parentId(), key -> new java.util.ArrayList<>()).add(chapter);
        }
        byParent.values().forEach(list -> list.sort(
                java.util.Comparator.comparingInt(LearnChapterView::ordinal)
                        .thenComparing(LearnChapterView::title)));
        List<LearnChapterView> ordered = new java.util.ArrayList<>(flat.size());
        appendLevel(byParent, null, ordered);
        return ordered;
    }

    private static void appendLevel(java.util.Map<UUID, List<LearnChapterView>> byParent,
                                    UUID parentId, List<LearnChapterView> out) {
        for (LearnChapterView chapter : byParent.getOrDefault(parentId, List.of())) {
            out.add(chapter);
            appendLevel(byParent, chapter.id(), out);
        }
    }

    /** 每个章节的切片正文按 ordinal 拼回（导出用；章节无切片时不出现）。 */
    public java.util.Map<UUID, String> chunkContents(UUID textbookId) {
        java.util.Map<UUID, StringBuilder> grouped = new java.util.LinkedHashMap<>();
        jdbc.query(
                "select chapter_id, content from learn_textbook_chunk "
                        + "where textbook_id = :textbookId order by chapter_id, ordinal",
                new MapSqlParameterSource("textbookId", textbookId),
                rs -> {
                    UUID chapterId = rs.getObject("chapter_id", UUID.class);
                    StringBuilder sb = grouped.computeIfAbsent(chapterId, key -> new StringBuilder());
                    if (!sb.isEmpty()) {
                        sb.append('\n');
                    }
                    sb.append(rs.getString("content"));
                });
        java.util.Map<UUID, String> result = new java.util.LinkedHashMap<>();
        grouped.forEach((key, value) -> result.put(key, value.toString()));
        return result;
    }

    /** 章节路径 -> 知识点名称，供标注展示。 */
    public Optional<String> chapterPath(UUID chapterId) {
        List<String> paths = jdbc.query(
                "select path from learn_textbook_chapter where id = :id",
                new MapSqlParameterSource("id", chapterId),
                (rs, rowNum) -> rs.getString(1));
        return paths.stream().findFirst();
    }

    public Optional<UUID> chapterIdOfKnowledgePoint(UUID knowledgePointId) {
        List<UUID> ids = jdbc.query(
                "select chapter_id from learn_knowledge_point where id = :id",
                new MapSqlParameterSource("id", knowledgePointId),
                (rs, rowNum) -> rs.getObject(1, UUID.class));
        return ids.stream().findFirst();
    }

    public boolean chapterExists(UUID chapterId) {
        Integer count = jdbc.queryForObject(
                "select count(*) from learn_textbook_chapter where id = :id",
                new MapSqlParameterSource("id", chapterId),
                Integer.class);
        return count != null && count > 0;
    }

    public Optional<String> knowledgePointName(UUID knowledgePointId) {
        List<String> names = jdbc.query(
                "select name from learn_knowledge_point where id = :id",
                new MapSqlParameterSource("id", knowledgePointId),
                (rs, rowNum) -> rs.getString(1));
        return names.stream().findFirst();
    }

    /**
     * pg_trgm 召回：相似度 + 关键词命中加权。
     * 学科/年级为空时不限制，用于「教材覆盖不到时仍给候选」。
     */
    public List<LearnRetrievalCandidate> recall(String query, String subject, String grade, int limit) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty()) {
            return List.of();
        }
        // 关键词取查询里最长的若干连续片段没有意义；直接把整段作为 LIKE 模式与 trigram 输入。
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%") + "%";
        return jdbc.query(
                "select ch.chapter_id, c.path, c.page_from, c.page_to, "
                        + "  ch.knowledge_point_id, k.name, ch.content, "
                        + "  similarity(ch.content, :q) + case when ch.content ilike :like then 0.35 else 0 end as score "
                        + "from learn_textbook_chunk ch "
                        + "join learn_textbook t on t.id = ch.textbook_id "
                        + "join learn_textbook_chapter c on c.id = ch.chapter_id "
                        + "left join learn_knowledge_point k on k.id = ch.knowledge_point_id "
                        + "where (:subject = '' or t.subject = :subject) "
                        + "  and (:grade = '' or t.grade = :grade) "
                        + "order by score desc, c.path "
                        + "limit :limit",
                new MapSqlParameterSource()
                        .addValue("q", q)
                        .addValue("like", like)
                        .addValue("subject", subject == null ? "" : subject)
                        .addValue("grade", grade == null ? "" : grade)
                        .addValue("limit", limit),
                (rs, rowNum) -> new LearnRetrievalCandidate(
                        rs.getObject("chapter_id", UUID.class),
                        rs.getString("path"),
                        (Integer) rs.getObject("page_from"),
                        (Integer) rs.getObject("page_to"),
                        rs.getObject("knowledge_point_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("content"),
                        rs.getDouble("score")));
    }

    /** 限定教材（与可选单元前缀）的 pg_trgm 召回（ADR-0052：#68b 自动章节关联）。 */
    public List<LearnRetrievalCandidate> recallScoped(String query, UUID textbookId, String unitPrefix, int limit) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty() || textbookId == null) {
            return List.of();
        }
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%") + "%";
        String prefix = unitPrefix == null ? "" : unitPrefix.strip();
        return jdbc.query(
                "select ch.chapter_id, c.path, c.page_from, c.page_to, "
                        + "  ch.knowledge_point_id, k.name, ch.content, "
                        + "  similarity(ch.content, :q) + case when ch.content ilike :like then 0.35 else 0 end as score "
                        + "from learn_textbook_chunk ch "
                        + "join learn_textbook_chapter c on c.id = ch.chapter_id "
                        + "left join learn_knowledge_point k on k.id = ch.knowledge_point_id "
                        + "where ch.textbook_id = :textbookId "
                        + "  and (:unitPrefix = '' or split_part(c.path, ' / ', 1) ilike :unitLike) "
                        + "order by score desc, c.path "
                        + "limit :limit",
                new MapSqlParameterSource()
                        .addValue("q", q)
                        .addValue("like", like)
                        .addValue("textbookId", textbookId)
                        .addValue("unitPrefix", prefix)
                        .addValue("unitLike", prefix + "%")
                        .addValue("limit", limit),
                (rs, rowNum) -> new LearnRetrievalCandidate(
                        rs.getObject("chapter_id", UUID.class),
                        rs.getString("path"),
                        (Integer) rs.getObject("page_from"),
                        (Integer) rs.getObject("page_to"),
                        rs.getObject("knowledge_point_id", UUID.class),
                        rs.getString("name"),
                        rs.getString("content"),
                        rs.getDouble("score")));
    }

    /**
     * 关键词召回（ADR-0058 #95）：题目题干与教材正文整句相似度极低，改用从 label/stem 提取的
     * 短关键词匹配章节标题/路径/知识点名/切片正文，按命中加权排序；限定教材与可选单元。
     */
    public List<LearnRetrievalCandidate> recallByKeywords(UUID textbookId, String unitPrefix,
                                                          String query, List<String> keywords, int limit) {
        if (textbookId == null || keywords == null || keywords.isEmpty()) {
            return List.of();
        }
        String prefix = unitPrefix == null ? "" : unitPrefix.strip();
        StringBuilder score = new StringBuilder("0");
        StringBuilder where = new StringBuilder();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("textbookId", textbookId);
        params.addValue("unitPrefix", prefix);
        params.addValue("unitLike", prefix + "%");
        params.addValue("q", query == null ? "" : query.strip());
        params.addValue("limit", limit);
        for (int i = 0; i < keywords.size(); i++) {
            String kw = keywords.get(i);
            String like = "%" + kw + "%";
            double weight = 1.0 + Math.max(0, kw.length() - 2) * 0.25;
            params.addValue("like" + i, like);
            params.addValue("w" + i, weight);
            score.append(" + (case when c.path ilike :like").append(i).append(" then 1.5 else 0 end)")
                    .append(" + (case when c.title ilike :like").append(i).append(" then 1.0 else 0 end)")
                    .append(" + (case when coalesce(k.name, '') ilike :like").append(i).append(" then 1.5 else 0 end)")
                    .append(" + (case when ch.content ilike :like").append(i).append(" then :w").append(i).append(" else 0 end)");
            if (i > 0) {
                where.append(" or ");
            }
            where.append("(c.path ilike :like").append(i)
                    .append(" or c.title ilike :like").append(i)
                    .append(" or coalesce(k.name, '') ilike :like").append(i)
                    .append(" or ch.content ilike :like").append(i).append(")");
        }
        return jdbc.query(
                "select ch.chapter_id, c.path, c.page_from, c.page_to, "
                        + "  ch.knowledge_point_id, k.name, ch.content, "
                        + "  (" + score + " + similarity(ch.content, :q)) as score "
                        + "from learn_textbook_chunk ch "
                        + "join learn_textbook_chapter c on c.id = ch.chapter_id "
                        + "left join learn_knowledge_point k on k.id = ch.knowledge_point_id "
                        + "where ch.textbook_id = :textbookId "
                        + "  and (:unitPrefix = '' or split_part(c.path, ' / ', 1) ilike :unitLike) "
                        + "  and (" + where + ") "
                        + "order by score desc, c.path limit :limit",
                params,
                (rs, rowNum) -> candidateRow(rs));
    }

    /** 跨教材关键词召回（无教材绑定时按 subject/grade 兜底，ADR-0058 #95）。 */
    public List<LearnRetrievalCandidate> recallByKeywords(String subject, String grade,
                                                          String query, List<String> keywords, int limit) {
        if (keywords == null || keywords.isEmpty()) {
            return List.of();
        }
        StringBuilder score = new StringBuilder("0");
        StringBuilder where = new StringBuilder();
        MapSqlParameterSource params = new MapSqlParameterSource();
        params.addValue("subject", subject == null ? "" : subject);
        params.addValue("grade", grade == null ? "" : grade);
        params.addValue("q", query == null ? "" : query.strip());
        params.addValue("limit", limit);
        for (int i = 0; i < keywords.size(); i++) {
            String kw = keywords.get(i);
            String like = "%" + kw + "%";
            double weight = 1.0 + Math.max(0, kw.length() - 2) * 0.25;
            params.addValue("like" + i, like);
            params.addValue("w" + i, weight);
            score.append(" + (case when c.path ilike :like").append(i).append(" then 1.5 else 0 end)")
                    .append(" + (case when c.title ilike :like").append(i).append(" then 1.0 else 0 end)")
                    .append(" + (case when coalesce(k.name, '') ilike :like").append(i).append(" then 1.5 else 0 end)")
                    .append(" + (case when ch.content ilike :like").append(i).append(" then :w").append(i).append(" else 0 end)");
            if (i > 0) {
                where.append(" or ");
            }
            where.append("(c.path ilike :like").append(i)
                    .append(" or c.title ilike :like").append(i)
                    .append(" or coalesce(k.name, '') ilike :like").append(i)
                    .append(" or ch.content ilike :like").append(i).append(")");
        }
        return jdbc.query(
                "select ch.chapter_id, c.path, c.page_from, c.page_to, "
                        + "  ch.knowledge_point_id, k.name, ch.content, "
                        + "  (" + score + " + similarity(ch.content, :q)) as score "
                        + "from learn_textbook_chunk ch "
                        + "join learn_textbook t on t.id = ch.textbook_id "
                        + "join learn_textbook_chapter c on c.id = ch.chapter_id "
                        + "left join learn_knowledge_point k on k.id = ch.knowledge_point_id "
                        + "where (:subject = '' or t.subject = :subject) "
                        + "  and (:grade = '' or t.grade = :grade) "
                        + "  and (" + where + ") "
                        + "order by score desc, c.path limit :limit",
                params,
                (rs, rowNum) -> candidateRow(rs));
    }

    private static LearnRetrievalCandidate candidateRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new LearnRetrievalCandidate(
                rs.getObject("chapter_id", UUID.class),
                rs.getString("path"),
                (Integer) rs.getObject("page_from"),
                (Integer) rs.getObject("page_to"),
                rs.getObject("knowledge_point_id", UUID.class),
                rs.getString("name"),
                rs.getString("content"),
                rs.getDouble("score"));
    }

    public int countChunks(String subject, String grade) {
        Integer count = jdbc.queryForObject(
                "select count(*) from learn_textbook_chunk ch "
                        + "join learn_textbook t on t.id = ch.textbook_id "
                        + "where (:subject = '' or t.subject = :subject) "
                        + "  and (:grade = '' or t.grade = :grade)",
                new MapSqlParameterSource()
                        .addValue("subject", subject == null ? "" : subject)
                        .addValue("grade", grade == null ? "" : grade),
                Integer.class);
        return count == null ? 0 : count;
    }
}
