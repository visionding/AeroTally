package com.aerotally.common.security.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;

/**
 * Convenience accessors for the current authenticated JWT principal.
 */
public final class SecurityUtils {

    private SecurityUtils() {
    }

    public static Optional<AuthUser> currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwtAuthenticationToken
                && jwtAuthenticationToken.isAuthenticated()) {
            return Optional.of(AuthUser.from(jwtAuthenticationToken.getToken()));
        }
        return Optional.empty();
    }
}
