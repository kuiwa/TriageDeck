package com.triagedeck.alert.api;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;

/**
 * 天气配置端点的参数/配置类错误统一映射为 {@code 400 VALIDATION_FAILED}，
 * 与契约 §0.3 的错误 envelope 保持一致。
 */
@RestControllerAdvice(assignableTypes = WeatherConfigController.class)
public class WeatherConfigExceptionHandler {

    private final TraceIds traceIds;

    public WeatherConfigExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @ExceptionHandler({ IllegalArgumentException.class, IllegalStateException.class })
    public ResponseEntity<ApiError> handleInvalidInput(Exception exception,
                                                       jakarta.servlet.http.HttpServletRequest request) {
        String message = WeatherErrorMessages.localize(
                exception.getMessage(), request.getLocale());
        if (message == null || message.isBlank()) {
            message = Messages.get(request.getLocale(), "error.weather.invalid");
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("VALIDATION_FAILED", message, traceIds.current()));
    }
}
