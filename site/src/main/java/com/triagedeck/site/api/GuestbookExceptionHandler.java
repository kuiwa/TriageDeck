package com.triagedeck.site.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.site.service.GuestbookRateLimitedException;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 把限流异常映射为契约错误 envelope（429 不能走 /error 的默认错误码）；
 * 请求体校验失败显式映射为 {@code 400 VALIDATION_FAILED}，不依赖容器默认页。
 */
@RestControllerAdvice(assignableTypes = GuestbookController.class)
public class GuestbookExceptionHandler {

    private final TraceIds traceIds;

    public GuestbookExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @ExceptionHandler(GuestbookRateLimitedException.class)
    public ResponseEntity<ApiError> handleRateLimited(HttpServletRequest request) {
        String message = Messages.get(request.getLocale(), "error.guestbook.rateLimited");
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(new ApiError("RATE_LIMITED", message, traceIds.current()));
    }

    @ExceptionHandler({ MethodArgumentNotValidException.class, HttpMessageNotReadableException.class })
    public ResponseEntity<ApiError> handleInvalidBody(HttpServletRequest request) {
        String message = Messages.get(request.getLocale(), "error.http.400");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("VALIDATION_FAILED", message, traceIds.current()));
    }
}
