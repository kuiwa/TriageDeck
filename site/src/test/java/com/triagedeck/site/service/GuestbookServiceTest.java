package com.triagedeck.site.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.triagedeck.security.auth.CurrentActor;
import com.triagedeck.site.api.GuestbookMessagePage;
import com.triagedeck.site.api.GuestbookMessageView;
import com.triagedeck.site.repo.GuestbookRepository;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class GuestbookServiceTest {

    private final GuestbookRepository repository = mock(GuestbookRepository.class);
    private final GuestbookRateLimiter rateLimiter = mock(GuestbookRateLimiter.class);
    private final GuestbookService service = new GuestbookService(repository, rateLimiter);
    private final CurrentActor guest = new CurrentActor("guest", "sub-guest", List.of("viewer"));

    @Test
    void should_trim_content_and_take_author_from_actor() {
        when(rateLimiter.tryAcquire("sub-guest")).thenReturn(true);

        GuestbookMessageView view = service.post(guest, "  hello  ");

        assertThat(view.author()).isEqualTo("guest");
        assertThat(view.content()).isEqualTo("hello");
        assertThat(view.id()).isNotNull();
        assertThat(view.createdAt()).isNotNull();
        verify(repository).insert(
                any(UUID.class), eq("guest"), eq("sub-guest"), eq("hello"), any(Instant.class));
    }

    @Test
    void should_reject_blank_content() {
        assertThatThrownBy(() -> service.post(guest, "   "))
                .isInstanceOf(ResponseStatusException.class);
        verify(repository, never()).insert(any(), any(), any(), any(), any());
    }

    @Test
    void should_reject_content_longer_than_limit() {
        String tooLong = "x".repeat(GuestbookService.MAX_CONTENT_LENGTH + 1);

        assertThatThrownBy(() -> service.post(guest, tooLong))
                .isInstanceOf(ResponseStatusException.class);
        verify(repository, never()).insert(any(), any(), any(), any(), any());
    }

    @Test
    void should_reject_when_rate_limited() {
        when(rateLimiter.tryAcquire("sub-guest")).thenReturn(false);

        assertThatThrownBy(() -> service.post(guest, "hello"))
                .isInstanceOf(GuestbookRateLimitedException.class);
        verify(repository, never()).insert(any(), any(), any(), any(), any());
    }

    @Test
    void should_clamp_page_size_to_maximum() {
        when(repository.count()).thenReturn(0L);
        when(repository.findPage(100, 100)).thenReturn(List.of());

        GuestbookMessagePage page = service.list(1, 500);

        assertThat(page.size()).isEqualTo(100);
        assertThat(page.page()).isEqualTo(1);
    }

    @Test
    void should_reject_negative_page() {
        assertThatThrownBy(() -> service.list(-1, 20))
                .isInstanceOf(ResponseStatusException.class);
    }
}
