package com.triagedeck.invest.domain;

import org.springframework.http.HttpStatus;

public class InvestException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    public InvestException(String code, String message, HttpStatus status) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public static InvestException validation(String message) {
        return new InvestException("INVEST_VALIDATION_FAILED", message, HttpStatus.BAD_REQUEST);
    }

    public static InvestException notFound(String message) {
        return new InvestException("INVEST_NOT_FOUND", message, HttpStatus.NOT_FOUND);
    }

    public static InvestException conflict(String message) {
        return new InvestException("INVEST_CONFLICT", message, HttpStatus.CONFLICT);
    }

    public static InvestException upstream(String message) {
        return new InvestException("INVEST_UPSTREAM_UNAVAILABLE", message, HttpStatus.SERVICE_UNAVAILABLE);
    }

    public static InvestException keycloak(String message) {
        return new InvestException("INVEST_KEYCLOAK_UNAVAILABLE", message, HttpStatus.SERVICE_UNAVAILABLE);
    }

    public String code() {
        return code;
    }

    public HttpStatus status() {
        return status;
    }
}
