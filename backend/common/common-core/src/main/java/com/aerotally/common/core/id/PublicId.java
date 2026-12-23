package com.aerotally.common.core.id;

/**
 * Opaque external identifiers with a type prefix (e.g. {@code usr_42}) so that
 * internal bigint keys are never exposed directly by the API.
 */
public final class PublicId {

    private PublicId() {
    }

    public static String encode(String prefix, long id) {
        return prefix + "_" + id;
    }

    /**
     * @throws IllegalArgumentException when the value is malformed or has a wrong prefix
     */
    public static long decode(String prefix, String value) {
        if (value == null) {
            throw new IllegalArgumentException("missing id");
        }
        String expected = prefix + "_";
        if (!value.startsWith(expected)) {
            throw new IllegalArgumentException("invalid id prefix");
        }
        String raw = value.substring(expected.length());
        try {
            long id = Long.parseLong(raw);
            if (id <= 0) {
                throw new IllegalArgumentException("id must be positive");
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("invalid id", ex);
        }
    }
}
