package com.aerotally.common.core.error;

import com.aerotally.common.core.trace.TraceContext;

import java.util.List;

/**
 * Uniform error body: {@code { code, message, details, traceId }}.
 */
public record ErrorResponse(String code, String message, List<FieldIssue> details, String traceId) {

    public ErrorResponse {
        details = details == null ? List.of() : List.copyOf(details);
    }

    public static ErrorResponse of(ErrorCode errorCode, String message, List<FieldIssue> details) {
        return new ErrorResponse(errorCode.code(), message, details, TraceContext.currentTraceId());
    }
}
