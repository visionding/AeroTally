package com.aerotally.common.core.trace;

import org.slf4j.MDC;

/**
 * Request-scoped trace id, bridged through SLF4J MDC.
 */
public final class TraceContext {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    private TraceContext() {
    }

    public static String currentTraceId() {
        String traceId = MDC.get(MDC_KEY);
        return traceId == null ? "" : traceId;
    }
}
