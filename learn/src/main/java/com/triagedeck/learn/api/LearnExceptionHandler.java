package com.triagedeck.learn.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.i18n.Messages;
import com.triagedeck.platform.trace.TraceIds;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
