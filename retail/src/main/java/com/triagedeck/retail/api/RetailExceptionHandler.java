package com.triagedeck.retail.api;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.retail.domain.RetailException;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(basePackages = "com.triagedeck.retail.api")
public class RetailExceptionHandler {

    private final TraceIds traceIds;

    public RetailExceptionHandler(TraceIds traceIds) {
        this.traceIds = traceIds;
    }

    @ExceptionHandler(RetailException.class)
    public ResponseEntity<ApiError> handleRetail(RetailException exception) {
        return ResponseEntity.status(exception.status())
                .body(new ApiError(exception.code(), exception.getMessage(), traceIds.current()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ApiError> handleValidation(Exception exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ApiError("RETAIL_VALIDATION_FAILED", "请求参数非法", traceIds.current()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleConflict(DataIntegrityViolationException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ApiError("RETAIL_DUPLICATE", "数据已存在或违反约束", traceIds.current()));
    }
}
