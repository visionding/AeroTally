package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collection;

final class WebRequestContext {

    private WebRequestContext() {
    }

    static HttpServletRequest currentRequest() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        throw new ApiException(ErrorCode.INTERNAL_ERROR, "当前请求上下文不可用");
    }

    static String cookie(String name) {
        Cookie[] cookies = currentRequest().getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    static String bearerToken() {
        String header = currentRequest().getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "缺少有效的认证凭证");
        }
        String token = header.substring(7).trim();
        if (token.isEmpty()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "缺少有效的认证凭证");
        }
        return token;
    }

    static String clientIp(Collection<String> trustedProxies) {
        HttpServletRequest request = currentRequest();
        String remote = request.getRemoteAddr();
        remote = remote == null || remote.isBlank() ? null : remote.trim();
        if (isTrustedProxy(remote, trustedProxies)) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                // The gateway overwrites X-Forwarded-For; take the last hop added by the trusted proxy.
                String last = forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
                if (!last.isEmpty()) {
                    return last;
                }
            }
        }
        return remote == null ? "unknown" : remote;
    }

    private static boolean isTrustedProxy(String remote, Collection<String> trustedProxies) {
        if (remote == null || trustedProxies == null) {
            return false;
        }
        for (String trusted : trustedProxies) {
            if (trusted != null && remote.equalsIgnoreCase(trusted.trim())) {
                return true;
            }
        }
        return false;
    }
}
