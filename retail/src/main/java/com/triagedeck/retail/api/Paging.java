package com.triagedeck.retail.api;

import com.triagedeck.retail.domain.RetailException;

import org.springframework.http.HttpStatus;

final class Paging {

    private Paging() {
    }

    static int page(Integer page) {
        if (page == null) {
            return 0;
        }
        if (page < 0) {
            throw new RetailException("RETAIL_VALIDATION_FAILED", "page 不能为负数", HttpStatus.BAD_REQUEST);
        }
        return page;
    }

    static int size(Integer size) {
        if (size == null) {
            return 20;
        }
        if (size < 1) {
            throw new RetailException("RETAIL_VALIDATION_FAILED", "size 必须大于 0", HttpStatus.BAD_REQUEST);
        }
        return Math.min(size, 100);
    }
}
