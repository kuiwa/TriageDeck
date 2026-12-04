package com.triagedeck.alert.api;

import com.triagedeck.alert.domain.Severity;
import java.util.Map;

/** 告警按严重级别汇总（openapi #13 {@code GET /api/alerts/severity-summary}）。 */
public record AlertSeveritySummaryView(
        /** 五个等级恒全部返回，缺省等级补 0；键为 Severity 枚举名 */
        Map<Severity, Long> counts,

        /** 各等级计数之和，与前端 {@code SeveritySummary.total} 语义一致 */
        long total
) {}