package com.triagedeck.retail.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.triagedeck.platform.error.ApiError;
import com.triagedeck.platform.trace.TraceIds;
import com.triagedeck.retail.domain.RetailException;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class RetailExceptionHandlerTest {

    private final TraceIds traceIds = mock(TraceIds.class);
    private final RetailExceptionHandler handler = new RetailExceptionHandler(traceIds);

    @Test
    void should_map_retail_exception_to_api_error() {
        when(traceIds.current()).thenReturn("trace-1");

        ResponseEntity<ApiError> response = handler.handleRetail(
                new RetailException("RETAIL_INSUFFICIENT_STOCK", "库存不足", HttpStatus.CONFLICT));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isEqualTo(
                new ApiError("RETAIL_INSUFFICIENT_STOCK", "库存不足", "trace-1"));
    }

    @Test
    void should_map_data_integrity_conflict() {
        when(traceIds.current()).thenReturn("trace-2");

        ResponseEntity<ApiError> response = handler.handleConflict(new DuplicateKeyException("dup"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().code()).isEqualTo("RETAIL_DUPLICATE");
        assertThat(response.getBody().traceId()).isEqualTo("trace-2");
    }
}
