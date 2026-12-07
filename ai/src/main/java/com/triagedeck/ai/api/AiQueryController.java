package com.triagedeck.ai.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;

import com.triagedeck.ai.service.AiQueryService;
import com.triagedeck.platform.security.RequirePermission;
import com.triagedeck.platform.trace.TraceIds;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * AI 自然语言查询接口（openapi #9 {@code POST /api/ai/query}）。
 * 权限 {@code ai:query}。仅读告警，不做任何写操作。
 */
@RestController
public class AiQueryController {

    private static final int MAX_QUESTION_LEN = 500;

    private final AiQueryService queryService;
    private final TraceIds traceIds;

    public AiQueryController(AiQueryService queryService, TraceIds traceIds) {
        this.queryService = queryService;
        this.traceIds = traceIds;
    }

    @PostMapping("/api/ai/query")
    @RequirePermission(obj = "ai", act = "query")
    public ResponseEntity<Object> query(@RequestBody AiQueryRequest request) {
        String question = request == null ? null : request.question();
        if (question == null || question.isBlank() || question.length() > MAX_QUESTION_LEN) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(new ApiError("VALIDATION_FAILED", Messages.get("error.questionInvalid", MAX_QUESTION_LEN), traceIds.current()));
        }

        try {
            return ResponseEntity.ok(toResponse(queryService.query(question, request.limit())));
        } catch (AiQueryService.AiQueryParseException e) {
            String hint = e.droppedFields.isEmpty()
                    ? Messages.get("error.aiUnparseable")
                    : Messages.get("error.aiUnparseableFields", e.droppedFields);
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                    .body(new ApiError("AI_UNPARSEABLE", hint, traceIds.current()));
        } catch (AiQueryService.AiQueryUnavailableException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiError("AI_UNAVAILABLE", Messages.get("error.aiUnavailable"), traceIds.current()));
        }
    }

    private static AiQueryResponse toResponse(AiQueryService.AiQueryResult result) {
        AiFilter filter = new AiFilter(
                "active",
                result.from() != null ? result.from().toString() : null,
                result.to() != null ? result.to().toString() : null,
                result.severities(), result.sources(), result.keyword(), null);
        List<AiQueryItem> items = result.items().stream().map(AiQueryItem::from).toList();
        return new AiQueryResponse(
                filter, items, result.total(), result.page(), result.size(),
                result.explanation(), result.droppedFields());
    }
}
