package com.triagedeck.learn.api;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.Size;

/** 修改任务信息（ADR-0057 #93）：字段为空表示保留原值；unitNo/unitLabel 同时为空表示「未知」。 */
public record LearnTaskUpdateRequest(
        @Size(max = 200) String title,
        UUID gradeId,
        Integer unitNo,
        @Size(max = 32) String unitLabel,
        LocalDate examDate) {
}
