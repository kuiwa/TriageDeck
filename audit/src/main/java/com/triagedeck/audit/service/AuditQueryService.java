package com.triagedeck.audit.service;

import com.triagedeck.audit.domain.AuditEventRow;
import com.triagedeck.audit.repo.AuditRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * 审计查询/导出服务（openapi #6 {@code GET /api/audit/events}、#7 {@code /events/export}）。
 * 负责时间跨度夹取与导出行数上限；api 层只做 HTTP 参数解析与响应组装。
 */
@Service
public class AuditQueryService {

    /** 查询时间跨度上限（契约 §3 #6：90 天）。 */
    private static final int MAX_SPAN_DAYS = 90;

    /** 单次导出行数上限（契约 §3 #7：5 万行）。 */
    private static final int MAX_EXPORT_ROWS = 50000;

    private final AuditRepository repository;

    public AuditQueryService(AuditRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public AuditEventPage list(Instant from, Instant to, String actor,
                               List<String> actions, List<String> outcomes, int page, int size) {
        Instant boundedTo = clampTo(from, to);
        String fromNorm = from.toString();
        List<AuditEventRow> rows =
                repository.findByCriteria(fromNorm, boundedTo, actor, actions, outcomes, page, size);
        int total = repository.countByCriteria(fromNorm, boundedTo, actor, actions, outcomes);
        return new AuditEventPage(rows, total);
    }

    /** 导出用：超过行数上限时抛 {@link ExportTooLargeException}，由 api 层转 422。 */
    @Transactional(readOnly = true)
    public List<AuditEventRow> exportRows(Instant from, Instant to, String actor,
                                          List<String> actions, List<String> outcomes) {
        Instant boundedTo = clampTo(from, to);
        String fromNorm = from.toString();
        int count = repository.countForExportLimit(fromNorm, boundedTo, actor, actions, outcomes);
        if (count > MAX_EXPORT_ROWS) {
            throw new ExportTooLargeException(MAX_EXPORT_ROWS);
        }
        return repository.findByCriteria(fromNorm, boundedTo, actor, actions, outcomes, 0, MAX_EXPORT_ROWS);
    }

    private static Instant clampTo(Instant from, Instant to) {
        Instant maxTo = from.plus(MAX_SPAN_DAYS, ChronoUnit.DAYS);
        return (to != null && to.isAfter(maxTo)) ? maxTo : to;
    }

    public record AuditEventPage(List<AuditEventRow> rows, int total) {
    }

    public static class ExportTooLargeException extends RuntimeException {
        private final int limit;

        public ExportTooLargeException(int limit) {
            super("export rows exceed limit " + limit);
            this.limit = limit;
        }

        public int limit() {
            return limit;
        }
    }
}
