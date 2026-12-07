package com.triagedeck.app.config;

import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;

import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 统一错误 envelope（契约 §0.3）：code/message/traceId。
 * 替换 Boot 默认 BasicErrorController，避免 /error 被安全链拒绝或返回非契约字段。
 */
@RestController
public class ApiErrorController implements ErrorController {

    private final TraceIds traceIds;

    public ApiErrorController(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @RequestMapping("/error")
    public ResponseEntity<ApiError> error(HttpServletRequest request) {
        Object attribute = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        HttpStatus status = attribute instanceof Integer code
                ? HttpStatus.resolve(code)
                : null;
        HttpStatus resolved = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(resolved)
                .body(new ApiError(
                        codeFor(resolved),
                        messageFor(resolved, request.getLocale()),
                        traceIds.current()));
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

    private static String messageFor(HttpStatus status, java.util.Locale locale) {
        String key = switch (status.value()) {
            case 400, 401, 403, 404, 405, 409, 422, 503 -> "error.http." + status.value();
            default -> "error.http.500";
        };
        return Messages.get(locale, key);
    }
}
