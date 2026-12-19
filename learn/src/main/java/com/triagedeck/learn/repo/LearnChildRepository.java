package com.triagedeck.learn.repo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.triagedeck.learn.api.LearnGradeView;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LearnChildRepository {

    /** 子档案行；对外由服务组装成 LearnChildView。 */
    public record ChildRow(UUID id, String name, Instant createdAt) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public LearnChildRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insertChild(UUID id, String ownerSubject, String name, Instant now) {
        jdbc.update(
                "insert into learn_child (id, owner_subject, name, created_at) "
                        + "values (:id, :owner, :name, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("owner", ownerSubject)
                        .addValue("name", name)
                        .addValue("now", Timestamp.from(now)));
    }

    public List<ChildRow> findChildren(String ownerSubject) {
        return jdbc.query(
                "select id, name, created_at from learn_child "
                        + "where owner_subject = :owner order by created_at, id",
                new MapSqlParameterSource("owner", ownerSubject),
                (rs, rowNum) -> new ChildRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getTimestamp("created_at").toInstant()));
    }

    /** 只返回属于该用户的子档案，避免按 id 猜别人的数据。 */
    public Optional<ChildRow> findChild(UUID id, String ownerSubject) {
        return jdbc.query(
                "select id, name, created_at from learn_child "
                        + "where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject),
                (rs, rowNum) -> new ChildRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getTimestamp("created_at").toInstant()))
                .stream().findFirst();
    }

    public boolean deleteChild(UUID id, String ownerSubject) {
        return jdbc.update(
                "delete from learn_child where id = :id and owner_subject = :owner",
                new MapSqlParameterSource().addValue("id", id).addValue("owner", ownerSubject)) > 0;
    }

    public List<LearnGradeView> findGrades(UUID childId) {
        return jdbc.query(
                "select id, grade, subject, publisher, edition, effective from learn_child_grade "
                        + "where child_id = :childId order by created_at, id",
                new MapSqlParameterSource("childId", childId),
                (rs, rowNum) -> new LearnGradeView(
                        rs.getObject("id", UUID.class),
                        rs.getString("grade"),
                        rs.getString("subject"),
                        rs.getString("publisher"),
                        rs.getString("edition"),
                        rs.getBoolean("effective")));
    }

    public Optional<LearnGradeView> findGrade(UUID childId, UUID gradeId) {
        return findGrades(childId).stream().filter(g -> g.id().equals(gradeId)).findFirst();
    }

    /** 按年级 id 查归属，避免按 id 猜别人的数据。 */
    public Optional<LearnGradeView> findGradeForOwner(UUID gradeId, String ownerSubject) {
        return jdbc.query(
                "select g.id, g.grade, g.subject, g.publisher, g.edition, g.effective "
                        + "from learn_child_grade g join learn_child c on c.id = g.child_id "
                        + "where g.id = :gradeId and c.owner_subject = :owner",
                new MapSqlParameterSource().addValue("gradeId", gradeId).addValue("owner", ownerSubject),
                (rs, rowNum) -> new LearnGradeView(
                        rs.getObject("id", UUID.class),
                        rs.getString("grade"),
                        rs.getString("subject"),
                        rs.getString("publisher"),
                        rs.getString("edition"),
                        rs.getBoolean("effective")))
                .stream().findFirst();
    }

    public void insertGrade(UUID id, UUID childId, String grade, String subject,
                            String publisher, String edition, boolean effective, Instant now) {
        jdbc.update(
                "insert into learn_child_grade "
                        + "(id, child_id, grade, subject, publisher, edition, effective, created_at) "
                        + "values (:id, :childId, :grade, :subject, :publisher, :edition, :effective, :now)",
                new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("childId", childId)
                        .addValue("grade", grade)
                        .addValue("subject", subject)
                        .addValue("publisher", publisher)
                        .addValue("edition", edition)
                        .addValue("effective", effective)
                        .addValue("now", Timestamp.from(now)));
    }

    /** 生效年级按学科唯一：先清空该孩子同一学科的其它 effective，再置本次目标（ADR-0067 #111）。 */
    public boolean markEffective(UUID childId, UUID gradeId) {
        int cleared = jdbc.update(
                "update learn_child_grade set effective = false "
                        + "where child_id = :childId and effective and id <> :gradeId "
                        + "  and subject = (select subject from learn_child_grade where id = :gradeId)",
                new MapSqlParameterSource().addValue("childId", childId).addValue("gradeId", gradeId));
        int updated = jdbc.update(
                "update learn_child_grade set effective = true "
                        + "where child_id = :childId and id = :gradeId",
                new MapSqlParameterSource().addValue("childId", childId).addValue("gradeId", gradeId));
        return updated > 0 || cleared > 0;
    }

    /** 取消该年级的生效状态（同孩子同学科不再有生效年级）。 */
    public boolean unmarkEffective(UUID childId, UUID gradeId) {
        return jdbc.update(
                "update learn_child_grade set effective = false "
                        + "where child_id = :childId and id = :gradeId and effective",
                new MapSqlParameterSource().addValue("childId", childId).addValue("gradeId", gradeId)) > 0;
    }

    /** 修改档案年级/教材绑定（ADR-0069 #48）：保留原生效状态。 */
    public boolean updateGrade(UUID childId, UUID gradeId, String grade, String subject,
                               String publisher, String edition) {
        return jdbc.update(
                "update learn_child_grade set grade = :grade, subject = :subject, "
                        + "  publisher = :publisher, edition = :edition "
                        + "where child_id = :childId and id = :gradeId",
                new MapSqlParameterSource()
                        .addValue("childId", childId)
                        .addValue("gradeId", gradeId)
                        .addValue("grade", grade)
                        .addValue("subject", subject)
                        .addValue("publisher", publisher)
                        .addValue("edition", edition)) > 0;
    }

    public boolean deleteGrade(UUID childId, UUID gradeId) {
        return jdbc.update(
                "delete from learn_child_grade where child_id = :childId and id = :gradeId",
                new MapSqlParameterSource().addValue("childId", childId).addValue("gradeId", gradeId)) > 0;
    }

    public Optional<LearnGradeView> findEffectiveGrade(UUID childId) {
        return findGrades(childId).stream().filter(LearnGradeView::effective).findFirst();
    }

    public Optional<LearnGradeView> findEffectiveGrade(UUID childId, String subject) {
        return findGrades(childId).stream()
                .filter(LearnGradeView::effective)
                .filter(grade -> grade.subject().equals(subject))
                .findFirst();
    }
}
