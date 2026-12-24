package com.aerotally.common.core.error;

import org.springframework.http.HttpStatus;

/**
 * Stable machine-readable error codes and their HTTP status mapping.
 * Full list is owned by docs/functional-design.md §7.5.
 */
public enum ErrorCode {
    VALIDATION_ERROR(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR"),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS"),
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "ACCOUNT_LOCKED"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "FORBIDDEN"),
    TENANT_DISABLED(HttpStatus.FORBIDDEN, "TENANT_DISABLED"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "NOT_FOUND"),
    CONFLICT(HttpStatus.CONFLICT, "CONFLICT"),
    LAST_TENANT_ADMIN(HttpStatus.CONFLICT, "LAST_TENANT_ADMIN"),
    QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "QUOTA_EXCEEDED"),
    CALC_BUSY(HttpStatus.TOO_MANY_REQUESTS, "CALC_BUSY"),
    QUOTA_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "QUOTA_UNAVAILABLE"),
    NAVDATA_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "NAVDATA_UNAVAILABLE"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR");

    private final HttpStatus status;
    private final String code;

    ErrorCode(HttpStatus status, String code) {
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
