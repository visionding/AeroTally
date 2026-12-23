package com.aerotally.common.core.api;

import com.aerotally.common.core.trace.TraceContext;

/**
 * Uniform success envelope: {@code { code, message, data, traceId }}.
 */
public record ApiResponse<T>(String code, String message, T data, String traceId) {

    public static final String OK_CODE = "OK";
    public static final String OK_MESSAGE = "success";

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(OK_CODE, OK_MESSAGE, data, TraceContext.currentTraceId());
    }

    public static ApiResponse<Void> ok() {
        return ok(null);
    }
}
