package com.triagedeck.learn.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LearnChildRequest(@NotBlank @Size(max = 64) String name) {
}
