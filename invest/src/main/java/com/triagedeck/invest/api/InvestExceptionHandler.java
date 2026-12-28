package com.triagedeck.invest.api;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.triagedeck.invest.domain.InvestException;
import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.trace.TraceIds;

@RestControllerAdvice(basePackages = "com.triagedeck.invest.api")
public class InvestExceptionHandler {

    private final TraceIds traceIds;

    public InvestExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @ExceptionHandler(InvestException.class)
    public ResponseEntity<ApiError> handleInvest(InvestException exception) {
        return ResponseEntity.status(exception.status())
                .body(new ApiError(exception.code(), exception.getMessage(), traceIds.current()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            IllegalArgumentException.class})
    public ResponseEntity<ApiError> handleValidation(Exception exception) {
        String message = exception instanceof IllegalArgumentException && exception.getMessage() != null
                ? exception.getMessage() : "请求参数非法";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("INVEST_VALIDATION_FAILED", message, traceIds.current()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleConflict(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("INVEST_CONFLICT", "数据已存在或违反约束", traceIds.current()));
    }
}
