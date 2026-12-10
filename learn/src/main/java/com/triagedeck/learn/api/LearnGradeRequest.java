package com.triagedeck.learn.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LearnGradeRequest(
        @NotBlank @Size(max = 16) String grade,
        @NotBlank @Size(max = 32) String subject,
        @Size(max = 64) String publisher,
        @Size(max = 32) String edition,
        boolean effective) {
}
