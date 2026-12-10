package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** from/to 为 ISO 日期（含端点，按业务时区解释）；taskIds 为空时取该窗口内全部已分析任务。 */
public record LearnStageReportRequest(
        @NotNull UUID childId,
        @NotNull String from,
        @NotNull String to,
        List<UUID> taskIds) {
}
