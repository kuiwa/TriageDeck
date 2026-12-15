package com.triagedeck.learn.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 修改任务名称（ADR-0056 #83）。 */
public record LearnTaskRenameRequest(
        @NotBlank @Size(max = 200) String title) {
}
