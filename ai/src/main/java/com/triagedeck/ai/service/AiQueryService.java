package com.triagedeck.ai.service;

import com.triagedeck.ai.AiGateway;
import com.triagedeck.ai.RelativeTimeResolver;
import com.triagedeck.ai.mapper.QueryFilterMapper;
import com.triagedeck.alert.api.AlertFilter;
import com.triagedeck.alert.api.AlertPageView;
import com.triagedeck.alert.api.AlertView;
import com.triagedeck.alert.api.port.AlertReadPort;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * AI 自然语言查询服务。
 * - 将自然语言 question 解析为受控 filter（当前为模拟解析，未接入真实模型）；
 * - 复用 {@link QueryFilterMapper} 做白名单校验，非法键 → 422 {@code AI_UNPARSEABLE}；
 * - 仅读 {@link AlertReadPort}，不调用任何写服务（符合 AGENTS §2.1.8）。
 */
@Service
public class AiQueryService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;

    private final AlertReadPort alertReadPort;
    private final TraceIds traceIds;
    private final AiGateway aiGateway;
    private final ZoneId businessZone;

    public AiQueryService(AlertReadPort alertReadPort,
                          TraceIds traceIds,
                          AiGateway aiGateway,
                          @Value("${app.business-zone:Asia/Shanghai}") String businessZone) {
        this.alertReadPort = alertReadPort;
        this.traceIds = traceIds;
        this.aiGateway = aiGateway;
        ZoneId zone;
        try {
            zone = ZoneId.of(businessZone == null || businessZone.isBlank() ? "Asia/Shanghai" : businessZone.trim());
        } catch (Exception e) {
            zone = ZoneOffset.UTC;
        }
        this.businessZone = zone;
    }

    @Transactional(readOnly = true)
    public AiQueryResult query(String question, Integer limitParam) {
        int limit = clampLimit(limitParam);

        if (!aiGateway.isEnabled()) {
            throw new AiQueryUnavailableException(traceIds.current());
        }

        Optional<String> modelJson = aiGateway.toFilterJson(question, LocaleContextHolder.getLocale());
        boolean degraded = modelJson.isEmpty();
        String filterJson = modelJson.orElseGet(() -> toJson(parseQuestionToFilter(question)));

        QueryFilterMapper.Result<AlertFilter> result = QueryFilterMapper.map(filterJson);

        // 服务端相对时间兜底：覆盖/补全模型对“今天/昨天/前天/最近N天”漏抽或算错的 from/to
        Optional<RelativeTimeResolver.Range> relative =
                RelativeTimeResolver.resolve(question, businessZone, ZonedDateTime.now(businessZone));

        AlertFilter filter;
        if (result.value != null) {
            filter = overrideRelativeTime(result.value, relative);
        } else if (relative.isPresent()) {
            // 模型没给出可用条件，但问题里有相对时间 → 用确定性时间范围兜底
            RelativeTimeResolver.Range r = relative.get();
            filter = new AlertFilter(null, null, null, r.from(), r.to());
        } else {
            throw new AiQueryParseException(result.droppedFields, traceIds.current());
        }

        AlertPageView page = alertReadPort.findAll(filter, 0, limit);

        List<String> severities = new ArrayList<>();
        if (filter.severity() != null) severities.add(filter.severity().name());
        List<String> sources = filter.source() != null ? List.of(filter.source()) : List.of();

        String explanation = degraded
                ? Messages.get("ai.explanation.degraded")
                : Messages.get("ai.explanation.model", aiGateway.modelName());

        return new AiQueryResult(
                filter.occurredAtFrom(),
                filter.occurredAtTo(),
                severities,
                sources,
                filter.keyword(),
                page.items(),
                page.total(),
                page.page(),
                page.size(),
                explanation,
                result.droppedFields);
    }

    private int clampLimit(Integer limit) {
        if (limit == null) return DEFAULT_LIMIT;
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    /**
     * 用服务端确定性相对时间覆盖/补全模型给出的 from/to：
     * - “今天/昨天/前天”：若模型的 from/to 本地日期都等于目标日期，则保留模型结果（尊重“下午/上午”等时段细分）；
     *   否则覆盖为目标日期整天。
     * - “最近N天”：稳定覆盖为 [现在-N天, 现在]。
     */
    private AlertFilter overrideRelativeTime(AlertFilter base, Optional<RelativeTimeResolver.Range> relative) {
        if (relative.isEmpty()) {
            return base;
        }
        RelativeTimeResolver.Range r = relative.get();
        if (r.dayScoped()) {
            boolean modelMatchesDay = base.occurredAtFrom() != null && base.occurredAtTo() != null
                    && LocalDate.ofInstant(base.occurredAtFrom(), businessZone).equals(r.day())
                    && LocalDate.ofInstant(base.occurredAtTo(), businessZone).equals(r.day());
            if (modelMatchesDay) {
                return base;
            }
        }
        return new AlertFilter(base.severity(), base.source(), base.keyword(), r.from(), r.to());
    }

    private Map<String, Object> parseQuestionToFilter(String question) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        String q = question.toLowerCase(Locale.ROOT);

        List<String> severities = new ArrayList<>();
        if (containsAny(q, new String[]{"critical", "致命", "严重"})) severities.add("CRITICAL");
        else if (containsAny(q, new String[]{"high", "高"})) severities.add("HIGH");
        else if (containsAny(q, new String[]{"medium", "中"})) severities.add("MEDIUM");
        else if (containsAny(q, new String[]{"low", "低"})) severities.add("LOW");
        else if (containsAny(q, new String[]{"info", "提示"})) severities.add("INFO");
        if (!severities.isEmpty()) map.put("severities", severities);

        String[] bizWords = new String[]{
                "支付", "订单", "登录", "数据库", "网络", "超时", "失败", "异常",
                "payment", "order", "login", "database", "network", "timeout", "failure", "error", "exception"};
        for (String w : bizWords) {
            if (q.contains(w.toLowerCase(Locale.ROOT))) {
                map.put("keyword", w);
                break;
            }
        }

        if (containsAny(q, new String[]{"昨天", "yesterday"})) {
            Instant yesterday = Instant.now()
                    .minus(1, ChronoUnit.DAYS)
                    .atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
            map.put("from", yesterday.toString());
            map.put("to", yesterday.plus(1, ChronoUnit.DAYS).minus(1, ChronoUnit.MILLIS).toString());
        } else if (containsAny(q, new String[]{"今天", "today"})) {
            Instant today = Instant.now()
                    .atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
            map.put("from", today.toString());
            map.put("to", today.plus(1, ChronoUnit.DAYS).minus(1, ChronoUnit.MILLIS).toString());
        } else if (containsAny(q, new String[]{"最近7天", "近七天", "7天", "last 7 days", "past 7 days", "7 days"})) {
            map.put("from", Instant.now().minus(7, ChronoUnit.DAYS).toString());
        }

        return map;
    }

    private boolean containsAny(String q, String[] words) {
        for (String w : words) {
            if (q.contains(w.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private String toJson(Map<String, Object> map) {
        if (map.isEmpty()) return "{}";
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(",");
            first = false;
            sb.append("\"").append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof List<?> list) {
                sb.append("[");
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) sb.append(",");
                    sb.append("\"").append(list.get(i)).append("\"");
                }
                sb.append("]");
            } else {
                sb.append("\"").append(v).append("\"");
            }
        }
        sb.append("}");
        return sb.toString();
    }

    /** 查询结果（service 层输出）；AiQueryResponse 由 api 层组装。 */
    public record AiQueryResult(
            Instant from,
            Instant to,
            List<String> severities,
            List<String> sources,
            String keyword,
            List<AlertView> items,
            long total,
            int page,
            int size,
            String explanation,
            List<String> droppedFields) {
    }

    public static class AiQueryParseException extends RuntimeException {
        public final List<String> droppedFields;
        public AiQueryParseException(List<String> droppedFields, String traceId) {
            super("AI_UNPARSEABLE: " + traceId);
            this.droppedFields = droppedFields != null ? droppedFields : List.of();
        }
    }

    public static class AiQueryUnavailableException extends RuntimeException {
        public AiQueryUnavailableException(String traceId) {
            super("AI_UNAVAILABLE: " + traceId);
        }
    }

}

