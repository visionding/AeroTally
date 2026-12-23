package com.aerotally.common.core.error;

/**
 * Field-level validation issue mapped to a request field by the frontend.
 */
public record FieldIssue(String field, String message) {
}
