package com.triagedeck.learn.api;

import jakarta.validation.constraints.Size;

/** 作业备注（ADR-0113）；空串表示清空。 */
public record LearnTaskNoteRequest(@Size(max = 2000) String note) {
}
