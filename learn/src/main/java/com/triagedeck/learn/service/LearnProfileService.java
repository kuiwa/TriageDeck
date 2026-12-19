package com.triagedeck.learn.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChildRequest;
import com.triagedeck.learn.api.LearnChildView;
import com.triagedeck.learn.api.LearnGradeImpactView;
import com.triagedeck.learn.api.LearnGradeRequest;
import com.triagedeck.learn.api.LearnGradeView;
import com.triagedeck.learn.api.LearnProfileView;
import com.triagedeck.learn.domain.LearnerRole;
import com.triagedeck.learn.repo.LearnChildRepository;
import com.triagedeck.learn.repo.LearnProfileRepository;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 档案、孩子与年级/教材绑定。所有查询都按 JWT subject 限定归属。 */
@Service
public class LearnProfileService {

    private final LearnProfileRepository profileRepository;
    private final LearnChildRepository childRepository;
    private final com.triagedeck.learn.repo.LearnTextbookRepository textbookRepository;
    private final com.triagedeck.learn.repo.LearnTaskRepository taskRepository;
    private final com.triagedeck.learn.repo.LearnSummaryRepository summaryRepository;
    private final LearnUploadStore uploadStore;

    public LearnProfileService(LearnProfileRepository profileRepository,
                               LearnChildRepository childRepository,
                               com.triagedeck.learn.repo.LearnTextbookRepository textbookRepository,
                               com.triagedeck.learn.repo.LearnTaskRepository taskRepository,
                               com.triagedeck.learn.repo.LearnSummaryRepository summaryRepository,
                               LearnUploadStore uploadStore) {
        this.profileRepository = profileRepository;
        this.childRepository = childRepository;
        this.textbookRepository = textbookRepository;
        this.taskRepository = taskRepository;
        this.summaryRepository = summaryRepository;
        this.uploadStore = uploadStore;
    }

    @Transactional(readOnly = true)
    public LearnProfileView getProfile(CurrentActor actor) {
        return profileRepository.find(actor.subject())
                .orElse(new LearnProfileView(actor.subject(), "", "", false));
    }

    @Transactional
    public LearnProfileView saveProfile(CurrentActor actor, String displayName, String role) {
        String normalizedRole = parseRole(role);
        String name = displayName == null ? "" : displayName.strip();
        if (name.isEmpty() || name.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        profileRepository.upsert(actor.subject(), name, normalizedRole, Instant.now());
        return new LearnProfileView(actor.subject(), name, normalizedRole, true);
    }

    @Transactional(readOnly = true)
    public List<LearnChildView> listChildren(CurrentActor actor) {
        List<LearnChildView> children = new ArrayList<>();
        for (LearnChildRepository.ChildRow row : childRepository.findChildren(actor.subject())) {
            List<LearnGradeView> grades = childRepository.findGrades(row.id()).stream()
                    .map(this::withTextbookState)
                    .toList();
            children.add(new LearnChildView(row.id(), row.name(), row.createdAt(), grades));
        }
        return children;
    }

    private LearnGradeView withTextbookState(LearnGradeView grade) {
        boolean missing = textbookRepository.findIdByKey(
                grade.subject(), grade.grade(), grade.publisher(), grade.edition()).isEmpty();
        return new LearnGradeView(grade.id(), grade.grade(), grade.subject(), grade.publisher(),
                grade.edition(), grade.effective(), missing);
    }

    @Transactional
    public LearnChildView createChild(CurrentActor actor, LearnChildRequest request) {
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        childRepository.insertChild(id, actor.subject(), name, now);
        return new LearnChildView(id, name, now, List.of());
    }

    /**
     * 删除孩子档案（ADR-0069 #114）：数据库外键级联删除年级、任务、图片记录、标注、总结与阶段汇总；
     * 同时清理这些任务落盘的图片目录，避免留下前端无法访问的孤儿文件。
     */
    @Transactional
    public void deleteChild(CurrentActor actor, UUID childId) {
        requireChild(actor, childId);
        List<UUID> taskIds = taskRepository.findTaskIdsByChild(childId);
        if (!childRepository.deleteChild(childId, actor.subject())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        for (UUID taskId : taskIds) {
            uploadStore.deleteTask(taskId);
        }
    }

    @Transactional
    public LearnGradeView addGrade(CurrentActor actor, UUID childId, LearnGradeRequest request) {
        requireChild(actor, childId);
        String grade = trimTo(request.grade(), 16);
        String subject = trimTo(request.subject(), 32);
        if (grade.isEmpty() || subject.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        UUID id = UUID.randomUUID();
        childRepository.insertGrade(id, childId, grade, subject,
                trimTo(request.publisher(), 64), trimTo(request.edition(), 32), true, Instant.now());
        childRepository.markEffective(childId, id);
        LearnGradeView created = new LearnGradeView(id, grade, subject,
                trimTo(request.publisher(), 64), trimTo(request.edition(), 32), true);
        return withTextbookState(created);
    }

    /** 修改年级/教材绑定（ADR-0069 #48）：教材失效后可重新选择教材。 */
    @Transactional
    public LearnGradeView updateGrade(CurrentActor actor, UUID childId, UUID gradeId,
                                      LearnGradeRequest request) {
        requireChild(actor, childId);
        LearnGradeView existing = childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String grade = trimTo(request.grade(), 16);
        String subject = trimTo(request.subject(), 32);
        if (grade.isEmpty() || subject.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            childRepository.updateGrade(childId, gradeId, grade, subject,
                    trimTo(request.publisher(), 64), trimTo(request.edition(), 32));
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        childRepository.markEffective(childId, gradeId);
        LearnGradeView updated = childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return withTextbookState(updated);
    }

    @Transactional
    public LearnGradeView markEffective(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        LearnGradeView grade = childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        childRepository.markEffective(childId, gradeId);
        return withTextbookState(new LearnGradeView(grade.id(), grade.grade(), grade.subject(),
                grade.publisher(), grade.edition(), true));
    }

    @Transactional
    public LearnGradeView unmarkEffective(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        LearnGradeView grade = childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        childRepository.unmarkEffective(childId, gradeId);
        return withTextbookState(new LearnGradeView(grade.id(), grade.grade(), grade.subject(),
                grade.publisher(), grade.edition(), false));
    }

    @Transactional(readOnly = true)
    public LearnGradeImpactView gradeImpact(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<UUID> taskIds = taskRepository.findTaskIdsByGrade(childId, gradeId);
        List<UUID> reportIds = summaryRepository.findReportIdsForTasks(taskIds);
        return new LearnGradeImpactView(taskIds.size(), reportIds.size());
    }

    @Transactional
    public void deleteGrade(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<UUID> taskIds = taskRepository.findTaskIdsByGrade(childId, gradeId);
        List<UUID> reportIds = summaryRepository.findReportIdsForTasks(taskIds);
        summaryRepository.deleteStageReports(reportIds);
        taskRepository.deleteTaskIds(taskIds);
        if (!childRepository.deleteGrade(childId, gradeId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        for (UUID taskId : taskIds) {
            uploadStore.deleteTask(taskId);
        }
    }

    @Transactional(readOnly = true)
    public LearnGradeView requireEffectiveGrade(CurrentActor actor, UUID childId) {
        requireChild(actor, childId);
        return childRepository.findEffectiveGrade(childId)
                .map(this::withTextbookState)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
    }

    public void requireChild(CurrentActor actor, UUID childId) {
        childRepository.findChild(childId, actor.subject())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** 按年级 id 取档案记录并校验归属；不属于当前用户时 404。 */
    @Transactional(readOnly = true)
    public LearnGradeView requireGrade(CurrentActor actor, UUID gradeId) {
        return childRepository.findGradeForOwner(gradeId, actor.subject())
                .map(this::withTextbookState)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public java.util.Optional<LearnGradeView> findGrade(UUID childId, UUID gradeId) {
        return childRepository.findGrade(childId, gradeId).map(this::withTextbookState);
    }

    public java.util.Optional<LearnGradeView> findEffectiveGrade(UUID childId) {
        return childRepository.findEffectiveGrade(childId).map(this::withTextbookState);
    }

    private static String parseRole(String role) {
        if (role == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return LearnerRole.valueOf(role.strip().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private static String trimTo(String value, int max) {
        String trimmed = value == null ? "" : value.strip();
        return trimmed.length() > max ? trimmed.substring(0, max) : trimmed;
    }
}
