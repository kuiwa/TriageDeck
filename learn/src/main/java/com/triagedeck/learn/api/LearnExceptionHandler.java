package com.triagedeck.learn.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * learn 模块的请求校验错误统一为契约 envelope：
 * 请求体非法、缺少 multipart part、上传超限都返回 {@code 400 VALIDATION_FAILED}，
 * 不走容器默认错误页（也就不会丢 code/traceId）。
 */
@RestControllerAdvice(basePackages = "com.triagedeck.learn.api")
public class LearnExceptionHandler {

    private final TraceIds traceIds;

    public LearnExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    /** 业务校验/状态错误（ResponseStatusException）保留 reason 作为 message，避免前端只看到通用 VALIDATION_FAILED（ADR-0122）。 */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> statusError(HttpServletRequest request, ResponseStatusException error) {
        HttpStatus status = HttpStatus.resolve(error.getStatusCode().value());
        HttpStatus resolved = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        String reason = error.getReason();
        String message = reason == null || reason.isBlank()
                ? Messages.get(request.getLocale(), "error.http." + resolved.value())
                : reason;
        return ResponseEntity.status(resolved)
                .body(new ApiError(codeFor(resolved), message, traceIds.current()));
    }

    private static String codeFor(HttpStatus status) {
        return switch (status.value()) {
            case 400 -> "VALIDATION_FAILED";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "ACCESS_DENIED";
            case 404 -> "NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 409 -> "ALREADY_CLEARED";
            case 422 -> "EXPORT_TOO_LARGE";
            case 503 -> "AI_UNAVAILABLE";
            default -> "INTERNAL_ERROR";
        };
    }

    @ExceptionHandler({
            MethodArgumentNotValidException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestPartException.class,
            MaxUploadSizeExceededException.class })
    public ResponseEntity<ApiError> invalidRequest(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("VALIDATION_FAILED",
                        Messages.get(request.getLocale(), "error.http.400"),
                        traceIds.current()));
    }
}
