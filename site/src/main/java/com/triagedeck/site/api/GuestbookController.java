package com.triagedeck.site.api;

import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.site.service.GuestbookService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

@RestController
public class GuestbookController {

    private final GuestbookService guestbookService;

    public GuestbookController(GuestbookService guestbookService) {
        this.guestbookService = guestbookService;
    }

    @PostMapping("/api/guestbook/messages")
    @RequirePermission(obj = "guestbook", act = "write")
    public GuestbookMessageView post(
            @AuthenticationPrincipal CurrentActor actor,
            @Valid @RequestBody GuestbookMessageRequest request) {
        return guestbookService.post(actor, request.content());
    }

    @GetMapping("/api/guestbook/messages")
    @RequirePermission(obj = "guestbook", act = "read")
    public GuestbookMessagePage list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return guestbookService.list(page, size);
    }
}
