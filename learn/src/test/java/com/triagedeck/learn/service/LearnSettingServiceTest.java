package com.triagedeck.learn.service;

import java.util.List;
import java.util.Optional;

import com.triagedeck.learn.api.LearnPromptPresetView;
import com.triagedeck.learn.repo.LearnSettingRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

class LearnSettingServiceTest {

    @Test
    void should_default_to_one_when_setting_missing_or_invalid() {
        LearnSettingRepository repository = mock(LearnSettingRepository.class);
        when(repository.findValue("ocr_retries")).thenReturn(Optional.empty());
        LearnSettingService service = new LearnSettingService(repository);
        assertThat(service.ocrRetries()).isEqualTo(1);

        when(repository.findValue("ocr_retries")).thenReturn(Optional.of("9"));
        assertThat(service.ocrRetries()).isEqualTo(1);

        when(repository.findValue("ocr_retries")).thenReturn(Optional.of("not-a-number"));
        assertThat(service.ocrRetries()).isEqualTo(1);

        when(repository.findValue("ocr_retries")).thenReturn(Optional.of("2"));
        assertThat(service.ocrRetries()).isEqualTo(2);
    }

    @Test
    void should_accept_zero_to_two_and_persist() {
        LearnSettingRepository repository = mock(LearnSettingRepository.class);
        LearnSettingService service = new LearnSettingService(repository);

        assertThat(service.updateOcrRetries(0)).isZero();
        verify(repository).upsert("ocr_retries", "0");

        assertThat(service.updateOcrRetries(2)).isEqualTo(2);
        verify(repository).upsert("ocr_retries", "2");
    }

    @Test
    void should_reject_out_of_range_retries() {
        LearnSettingService service = new LearnSettingService(mock(LearnSettingRepository.class));

        assertThatThrownBy(() -> service.updateOcrRetries(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateOcrRetries(3))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test
    void should_store_and_trim_prompt_extra_with_length_limit() {
        LearnSettingRepository repository = mock(LearnSettingRepository.class);
        LearnSettingService service = new LearnSettingService(repository);

        assertThat(service.updateRecognizePromptExtra("  忽略红色批注  ")).isEqualTo("忽略红色批注");
        verify(repository).upsert("recognize_prompt_extra", "忽略红色批注");

        assertThat(service.updateRecognizePromptExtra("")).isEmpty();
        assertThatThrownBy(() -> service.updateRecognizePromptExtra("x".repeat(1001)))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void should_save_multiple_prompt_presets_and_sync_active_content() {
        LearnSettingRepository repository = mock(LearnSettingRepository.class);
        LearnSettingService service = new LearnSettingService(repository);

        List<LearnPromptPresetView> saved = service.updatePromptPresets(List.of(
                new LearnPromptPresetView("a", "数学", "只标数学错题"),
                new LearnPromptPresetView("b", "英语", "忽略听力")), "b");

        assertThat(saved).hasSize(2);
        verify(repository).upsert("recognize_prompt_presets",
                "[{\"id\":\"a\",\"name\":\"数学\",\"content\":\"只标数学错题\"},"
                        + "{\"id\":\"b\",\"name\":\"英语\",\"content\":\"忽略听力\"}]");
        verify(repository).upsert("recognize_prompt_active_id", "b");
        verify(repository).upsert("recognize_prompt_extra", "忽略听力");
    }

    @Test
    void should_fallback_to_first_preset_when_active_id_missing() {
        LearnSettingRepository repository = mock(LearnSettingRepository.class);
        LearnSettingService service = new LearnSettingService(repository);

        service.updatePromptPresets(List.of(
                new LearnPromptPresetView("a", "数学", "只标数学错题"),
                new LearnPromptPresetView("b", "英语", "忽略听力")), "missing");

        verify(repository).upsert("recognize_prompt_active_id", "a");
        verify(repository).upsert("recognize_prompt_extra", "只标数学错题");
    }

    @Test
    void should_reject_too_many_presets() {
        LearnSettingService service = new LearnSettingService(mock(LearnSettingRepository.class));
        List<LearnPromptPresetView> presets = java.util.stream.IntStream.range(0, 21)
                .mapToObj(i -> new LearnPromptPresetView("id" + i, "n" + i, "c" + i))
                .toList();

        assertThatThrownBy(() -> service.updatePromptPresets(presets, "id0"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

}
