package com.triagedeck.site.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.site.api.GuestbookMessagePage;
import com.triagedeck.site.api.GuestbookMessageView;
import com.triagedeck.site.repo.GuestbookRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GuestbookService {

    static final int MAX_CONTENT_LENGTH = 1000;
    static final int MAX_PAGE_SIZE = 100;

    private final GuestbookRepository repository;
    private final GuestbookRateLimiter rateLimiter;

    public GuestbookService(GuestbookRepository repository, GuestbookRateLimiter rateLimiter) {
        this.repository = repository;
        this.rateLimiter = rateLimiter;
    }

    @Transactional
    public GuestbookMessageView post(CurrentActor actor, String content) {
        String normalized = content == null ? "" : content.strip();
        if (normalized.isEmpty() || normalized.length() > MAX_CONTENT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "guestbook.content.invalid");
        }
        if (!rateLimiter.tryAcquire(actor.subject())) {
            throw new GuestbookRateLimitedException();
        }
        UUID id = UUID.randomUUID();
        Instant createdAt = Instant.now();
        repository.insert(id, actor.username(), actor.subject(), normalized, createdAt);
        return new GuestbookMessageView(id, actor.username(), normalized, createdAt);
    }

    @Transactional(readOnly = true)
    public GuestbookMessagePage list(int page, int size) {
        if (page < 0 || size < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "guestbook.pagination.invalid");
        }
        int effectiveSize = Math.min(size, MAX_PAGE_SIZE);
        long total = repository.count();
        List<GuestbookMessageView> items = repository.findPage(effectiveSize, page * effectiveSize);
        return new GuestbookMessagePage(items, total, page, effectiveSize);
    }
}
