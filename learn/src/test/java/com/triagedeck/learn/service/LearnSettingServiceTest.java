package com.triagedeck.learn.service;

import java.util.Optional;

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
                .isInstanceOf(IllegalArgumentException.class);
    }

}
