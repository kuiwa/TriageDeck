package com.triagedeck.learn.api;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.service.LearnTextbookParseService;
import com.triagedeck.learn.service.LearnTextbookService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.security.auth.PermissionService;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

/** 教材目录、导入与解析（契约 #32–#35、#52–#54）。 */
@RestController
public class LearnTextbookController {

    private final LearnTextbookService service;
    private final LearnTextbookParseService parseService;
    private final LearnProperties properties;
    private final PermissionService permissionService;

    public LearnTextbookController(LearnTextbookService service,
                                   LearnTextbookParseService parseService,
                                   LearnProperties properties,
                                   PermissionService permissionService) {
        this.service = service;
        this.parseService = parseService;
        this.properties = properties;
        this.permissionService = permissionService;
    }

    @GetMapping("/api/learn/textbooks")
    @RequirePermission(obj = "learn", act = "read")
    public List<LearnTextbookView> list(@RequestParam(defaultValue = "") String subject,
                                        @RequestParam(defaultValue = "") String grade) {
        return service.list(subject, grade);
    }

    @GetMapping("/api/learn/textbooks/{id}")
    @RequirePermission(obj = "learn", act = "read")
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

    @DeleteMapping("/api/learn/textbooks/{id}")
    @RequirePermission(obj = "learn", act = "curate")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    /**
     * #54 前端据此显隐管理区。learn 子域只反代 /api/learn/，因此不借用 /api/whoami。
     * 隐藏只是体验，安全边界仍是 Casbin（导入/删除都要求 learn:curate）。
     */
    @GetMapping("/api/learn/capabilities")
    @RequirePermission(obj = "learn", act = "read")
    public LearnCapabilitiesView capabilities(@AuthenticationPrincipal CurrentActor actor) {
        return new LearnCapabilitiesView(
                permissionService.isAllowed(Set.copyOf(actor.roles()), "learn", "curate"));
    }

    /** #53 导出为与导入同构的结构，供管理员修改后回传。 */
    @GetMapping("/api/learn/textbooks/{id}/export")
    @RequirePermission(obj = "learn", act = "read")
    public LearnTextbookDraft export(@PathVariable UUID id) {
        return service.export(id);
    }

    /** #52 docx/pdf → 可编辑草稿；不落库，管理员校对后再调导入接口。 */
    @PostMapping(value = "/api/learn/textbooks/parse", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @RequirePermission(obj = "learn", act = "curate")
    public LearnTextbookDraft parse(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.getSize() > properties.getMaxDocumentBytes()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return parseService.parse(file.getOriginalFilename(), file.getContentType(), file.getBytes());
    }
}
