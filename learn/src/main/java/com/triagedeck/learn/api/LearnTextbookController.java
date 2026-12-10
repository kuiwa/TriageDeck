package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import com.triagedeck.learn.config.LearnProperties;
import com.triagedeck.learn.domain.TextbookSource;
import com.triagedeck.learn.service.LearnTextbookService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;

import jakarta.validation.Valid;

/** 教材目录与导入（契约 #32–#35）。 */
@RestController
public class LearnTextbookController {

    private final LearnTextbookService service;
    private final LearnProperties properties;

    public LearnTextbookController(LearnTextbookService service, LearnProperties properties) {
        this.service = service;
        this.properties = properties;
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
}
