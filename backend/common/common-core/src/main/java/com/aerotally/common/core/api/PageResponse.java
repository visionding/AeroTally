package com.aerotally.common.core.api;

import java.util.List;

/**
 * Uniform page envelope: {@code { items, page, size, total }}.
 */
public record PageResponse<T>(List<T> items, int page, int size, long total) {

    public PageResponse {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
