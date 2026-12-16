package com.triagedeck.learn.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.triagedeck.learn.api.LearnChildRequest;
import com.triagedeck.learn.api.LearnChildView;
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

    public LearnProfileService(LearnProfileRepository profileRepository,
                               LearnChildRepository childRepository) {
        this.profileRepository = profileRepository;
        this.childRepository = childRepository;
    }

    @Transactional(readOnly = true)
    public LearnProfileView getProfile(CurrentActor actor) {
        return profileRepository.find(actor.subject())
                .orElse(new LearnProfileView("", "", false));
    }

    @Transactional
    public LearnProfileView saveProfile(CurrentActor actor, String displayName, String role) {
        String normalizedRole = parseRole(role);
        String name = displayName == null ? "" : displayName.strip();
        if (name.isEmpty() || name.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        profileRepository.upsert(actor.subject(), name, normalizedRole, Instant.now());
        return new LearnProfileView(name, normalizedRole, true);
    }

    @Transactional(readOnly = true)
    public List<LearnChildView> listChildren(CurrentActor actor) {
        List<LearnChildView> children = new ArrayList<>();
        for (LearnChildRepository.ChildRow row : childRepository.findChildren(actor.subject())) {
            children.add(new LearnChildView(row.id(), row.name(), row.createdAt(),
                    childRepository.findGrades(row.id())));
        }
        return children;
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

    @Transactional
    public void deleteChild(CurrentActor actor, UUID childId) {
        if (!childRepository.deleteChild(childId, actor.subject())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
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
        boolean effective = request.effective()
                || childRepository.findEffectiveGrade(childId, subject).isEmpty();
        childRepository.insertGrade(id, childId, grade, subject,
                trimTo(request.publisher(), 64), trimTo(request.edition(), 32), effective, Instant.now());
        if (effective) {
            childRepository.markEffective(childId, id);
        }
        return new LearnGradeView(id, grade, subject,
                trimTo(request.publisher(), 64), trimTo(request.edition(), 32), effective);
    }

    @Transactional
    public LearnGradeView markEffective(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        LearnGradeView grade = childRepository.findGrade(childId, gradeId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        childRepository.markEffective(childId, gradeId);
        return new LearnGradeView(grade.id(), grade.grade(), grade.subject(),
                grade.publisher(), grade.edition(), true);
    }

    @Transactional
    public void deleteGrade(CurrentActor actor, UUID childId, UUID gradeId) {
        requireChild(actor, childId);
        if (!childRepository.deleteGrade(childId, gradeId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @Transactional(readOnly = true)
    public LearnGradeView requireEffectiveGrade(CurrentActor actor, UUID childId) {
        requireChild(actor, childId);
        return childRepository.findEffectiveGrade(childId)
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
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public java.util.Optional<LearnGradeView> findGrade(UUID childId, UUID gradeId) {
        return childRepository.findGrade(childId, gradeId);
    }

    public java.util.Optional<LearnGradeView> findEffectiveGrade(UUID childId) {
        return childRepository.findEffectiveGrade(childId);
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
