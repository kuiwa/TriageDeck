package com.triagedeck.site.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.ZoneId;

import com.triagedeck.site.api.SiteVisitView;
import com.triagedeck.site.repo.SiteVisitRepository;

import org.junit.jupiter.api.Test;

class SiteVisitServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final SiteVisitRepository repository = mock(SiteVisitRepository.class);
    private final SiteVisitService service = new SiteVisitService(repository, ZONE.getId());

    @Test
    void should_increment_today_and_return_counts_when_record() {
        when(repository.increment(any(LocalDate.class))).thenReturn(3L);
        when(repository.total()).thenReturn(10L);

        SiteVisitView view = service.record();

        assertThat(view).isEqualTo(new SiteVisitView(3L, 10L));
        verify(repository).increment(LocalDate.now(ZONE));
    }

    @Test
    void should_read_without_increment_when_current() {
        when(repository.find(any(LocalDate.class))).thenReturn(2L);
        when(repository.total()).thenReturn(9L);

        SiteVisitView view = service.current();

        assertThat(view).isEqualTo(new SiteVisitView(2L, 9L));
        verify(repository, never()).increment(any());
    }
}
