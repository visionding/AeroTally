package com.aerotally.common.core.error;

import java.util.List;

/**
 * Business error carrying an {@link ErrorCode}; mapped by {@link GlobalExceptionHandler}.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode errorCode;
    private final List<FieldIssue> details;

    public ApiException(ErrorCode errorCode, String message) {
        this(errorCode, message, List.of());
    }

    public ApiException(ErrorCode errorCode, String message, List<FieldIssue> details) {
        super(message);
        this.errorCode = errorCode;
        this.details = details == null ? List.of() : List.copyOf(details);
    }

    public static ApiException validation(String field, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, "请求参数校验失败",
                List.of(new FieldIssue(field, message)));
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public List<FieldIssue> details() {
        return details;
    }
}
