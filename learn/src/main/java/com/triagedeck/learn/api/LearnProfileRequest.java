package com.triagedeck.learn.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 保存档案：role 取 PARENT / TEACHER / STUDENT（调用方做枚举校验后落库）。 */
public record LearnProfileRequest(
        @NotBlank @Size(max = 128) String displayName,
        @NotBlank String role) {
}
