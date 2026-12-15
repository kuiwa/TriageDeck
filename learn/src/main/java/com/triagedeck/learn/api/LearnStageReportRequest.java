package com.triagedeck.learn.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/**
 * from/to 为 ISO 日期（含端点，按业务时区解释），均可为空（ADR-0061 #99）：
 * taskIds 非空时缺失端按所选任务日期推导；taskIds 为空时两者必填，取该窗口内全部已分析任务。
 */
public record LearnStageReportRequest(
        @NotNull UUID childId,
        String from,
        String to,
        List<UUID> taskIds) {
}
