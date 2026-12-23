package com.aerotally.common.security.jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Small helpers for reading list-valued JWT claims.
 */
public final class AuthClaims {

    private AuthClaims() {
    }

    public static List<String> stringList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        List<String> result = new ArrayList<>(collection.size());
        for (Object item : collection) {
            if (item != null) {
                result.add(item.toString());
            }
        }
        return result;
    }
}
