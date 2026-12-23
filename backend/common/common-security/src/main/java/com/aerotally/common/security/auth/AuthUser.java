package com.aerotally.common.security.auth;

import com.aerotally.common.security.jwt.JwtClaims;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Authenticated principal derived from a verified access token.
 */
public record AuthUser(
        long userId,
        Long tenantId,
        String tenantCode,
        List<String> roles,
        List<String> permissions,
        boolean platformAdmin
) {
    public AuthUser {
        roles = roles == null ? List.of() : List.copyOf(roles);
        permissions = permissions == null ? List.of() : List.copyOf(permissions);
    }

    public static AuthUser from(Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());
        Long tenantId = asLong(jwt.getClaim(JwtClaims.TENANT_ID));
        String tenantCode = jwt.getClaimAsString(JwtClaims.TENANT_CODE);
        List<String> roles = asStringList(jwt.getClaim(JwtClaims.ROLES));
        List<String> permissions = asStringList(jwt.getClaim(JwtClaims.PERMISSIONS));
        boolean platformAdmin = Boolean.TRUE.equals(jwt.getClaim(JwtClaims.PLATFORM_ADMIN));
        return new AuthUser(userId, tenantId, tenantCode, roles, permissions, platformAdmin);
    }

    public boolean hasPermission(String permission) {
        return permissions.contains(permission);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    private static Long asLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.valueOf(value.toString());
    }

    private static List<String> asStringList(Object value) {
        if (!(value instanceof Collection<?> collection)) {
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
