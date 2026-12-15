package com.nimbus.saas.service;

import org.springframework.http.HttpStatus;

/** A business-rule failure rendered as an RFC 7807 problem (see ApiExceptionHandler). */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String title;
    private final String code;

    public ApiException(HttpStatus status, String title, String detail, String code) {
        super(detail);
        this.status = status;
        this.title = title;
        this.code = code;
    }

    public static ApiException notFound(String what) {
        return new ApiException(HttpStatus.NOT_FOUND, "Not found", what + " was not found.", "not_found");
    }

    public static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, "Conflict", detail, "conflict");
    }

    public static ApiException badRequest(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "Invalid request", detail, "invalid_request");
    }

    public static ApiException forbidden(String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, "Forbidden", detail, "forbidden");
    }

    /** 402: the action needs a bigger plan. The UI turns this code into an upgrade prompt. */
    public static ApiException planLimit(String detail) {
        return new ApiException(HttpStatus.PAYMENT_REQUIRED, "Plan limit reached", detail, "plan_limit");
    }

    public HttpStatus status() { return status; }
    public String title() { return title; }
    public String code() { return code; }
}
