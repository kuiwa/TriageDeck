package com.triagedeck.learn.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record LearnTaskCreateRequest(
        @NotNull UUID childId,
        UUID gradeId,
        @Size(max = 200) String title) {
}
