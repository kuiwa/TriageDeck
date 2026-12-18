package com.triagedeck.learn.api;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.service.LearnTextbookJobService;
import com.triagedeck.learn.service.LearnTextbookService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;

import jakarta.validation.Valid;

/** 教材目录、导入、导出与解析任务（契约 #32–#35、#53–#58）。 */
@RestController
public class LearnTextbookController {

    private final LearnTextbookService service;
    private final LearnTextbookJobService jobService;
    private final LearnProperties properties;
    private final PermissionService permissionService;

    public LearnTextbookController(LearnTextbookService service,
                                   LearnTextbookJobService jobService,
                                   LearnProperties properties,
                                   PermissionService permissionService) {
        this.service = service;
        this.jobService = jobService;
        this.properties = properties;
        this.permissionService = permissionService;
    }

    /** 孩子档案选择年级用的教材基础选项（普通用户可读，不含章节与正文；ADR-0069 #118）。 */
    @GetMapping("/api/learn/textbook-options")
    @RequirePermission(obj = "learn", act = "read")
    public List<com.triagedeck.learn.api.LearnTextbookOptionView> options() {
        return service.options();
    }

    @GetMapping("/api/learn/textbooks")
    @RequirePermission(obj = "learn", act = "curate")
    public List<LearnTextbookView> list(@RequestParam(defaultValue = "") String subject,
                                        @RequestParam(defaultValue = "") String grade) {
        return service.list(subject, grade);
    }

    @GetMapping("/api/learn/textbooks/{id}")
    @RequirePermission(obj = "learn", act = "curate")
    public LearnTextbookDetailView detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @PostMapping("/api/learn/textbooks/import")
    @RequirePermission(obj = "learn", act = "curate")
    public LearnTextbookDetailView importTextbook(@AuthenticationPrincipal CurrentActor actor,
                                                   @Valid @RequestBody LearnTextbookImportRequest request,
                                                   HttpServletRequest servletRequest) {
        long length = servletRequest.getContentLengthLong();
        if (length > properties.getMaxTextbookBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return service.importTextbook(actor.subject(), request, TextbookSource.UPLOADED);
    }

    /** 正在使用该教材的孩子档案：删除前提示确认（ADR-0069 #48）。 */
    @GetMapping("/api/learn/textbooks/{id}/linked-children")
    @RequirePermission(obj = "learn", act = "curate")
    public List<LearnLinkedChildView> linkedChildren(@PathVariable UUID id) {
        return service.linkedChildren(id);
    }

    /** 删除教材；有孩子档案引用时需 force=true 确认（ADR-0069 #48）。 */
    @DeleteMapping("/api/learn/textbooks/{id}")
    @RequirePermission(obj = "learn", act = "curate")
    public void delete(@PathVariable UUID id,
                       @RequestParam(defaultValue = "false") boolean force) {
        service.delete(id, force);
    }

    /**
     * #54 前端据此显隐管理区。learn 子域只反代 /api/learn/，因此不借用 /api/whoami。
     * 隐藏只是体验，安全边界仍是 Casbin（导入/删除都要求 learn:curate）。
     */
    @GetMapping("/api/learn/capabilities")
    @RequirePermission(obj = "learn", act = "read")
    public LearnCapabilitiesView capabilities(@AuthenticationPrincipal CurrentActor actor) {
        return new LearnCapabilitiesView(
                permissionService.isAllowed(Set.copyOf(actor.roles()), "learn", "curate"),
                permissionService.isAllowed(Set.copyOf(actor.roles()), "learn", "configure"));
    }

    /** #53 导出为与导入同构的结构，供管理员修改后回传。 */
    @GetMapping("/api/learn/textbooks/{id}/export")
    @RequirePermission(obj = "learn", act = "curate")
    public LearnTextbookDraft export(@PathVariable UUID id) {
        return service.export(id);
    }

    /**
     * #55 建解析任务：流式落盘后立即返回 202，解析在后台进行。
     *
     * <p>{@code reference} 是可选的 MinerU Markdown：只用于校对预览与标题序列比对，
     * 不参与建库（ADR-0045 §1）。</p>
     */
    @PostMapping(value = "/api/learn/textbook-jobs", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequirePermission(obj = "learn", act = "curate")
    public ResponseEntity<LearnTextbookJobView> createJob(
            @AuthenticationPrincipal CurrentActor actor,
            @RequestPart("file") MultipartFile file,
            @RequestPart(value = "reference", required = false) MultipartFile reference) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(jobService.create(actor, file, reference));
    }

    /** 校对参考 Markdown 原文（未上传时为 404）。 */
    @GetMapping(value = "/api/learn/textbook-jobs/{id}/reference", produces = "text/markdown;charset=UTF-8")
    @RequirePermission(obj = "learn", act = "curate")
    public ResponseEntity<String> reference(@AuthenticationPrincipal CurrentActor actor,
                                            @PathVariable UUID id) {
        return ResponseEntity.ok(jobService.reference(actor, id));
    }

    /** #56 最近任务（默认 20，最多 50）。 */
    @GetMapping("/api/learn/textbook-jobs")
    @RequirePermission(obj = "learn", act = "curate")
    public List<LearnTextbookJobView> jobs(@AuthenticationPrincipal CurrentActor actor,
                                           @RequestParam(defaultValue = "20") int limit) {
        return jobService.list(actor, limit);
    }

    /** #57 任务详情：READY 时带草稿。 */
    @GetMapping("/api/learn/textbook-jobs/{id}")
    @RequirePermission(obj = "learn", act = "curate")
    public LearnTextbookJobDetail job(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        return jobService.detail(actor, id);
    }

    /** #58 删除任务与草稿（原文件在解析结束时已删）。 */
    @DeleteMapping("/api/learn/textbook-jobs/{id}")
    @RequirePermission(obj = "learn", act = "curate")
    public void deleteJob(@AuthenticationPrincipal CurrentActor actor, @PathVariable UUID id) {
        jobService.delete(actor, id);
    }
}
