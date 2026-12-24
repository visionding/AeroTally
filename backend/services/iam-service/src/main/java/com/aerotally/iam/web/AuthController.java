package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.generated.api.AuthApi;
import com.aerotally.iam.generated.model.AuthSessionResult;
import com.aerotally.iam.generated.model.LoginRequest;
import com.aerotally.iam.generated.model.LoginResult;
import com.aerotally.iam.generated.model.MessageResponse;
import com.aerotally.iam.generated.model.MessageResult;
import com.aerotally.iam.generated.model.SelectTenantRequest;
import com.aerotally.iam.service.AuthService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController implements AuthApi {

    private final AuthService authService;
    private final AuthProperties properties;

    public AuthController(AuthService authService, AuthProperties properties) {
        this.authService = authService;
        this.properties = properties;
    }

    @Override
    public ResponseEntity<LoginResult> login(LoginRequest loginRequest) {
        AuthService.LoginOutcome outcome = authService.login(
                loginRequest.getEmail(), loginRequest.getPassword(), loginRequest.getTenantCode(), WebRequestContext.clientIp(properties.getTrustedProxies()));
        HttpHeaders headers = new HttpHeaders();
        if (outcome.refreshToken() != null) {
            headers.add(HttpHeaders.SET_COOKIE, buildRefreshCookie(outcome.refreshToken()).toString());
        }
        LoginResult body = new LoginResult("OK", "success", outcome.response(), TraceContext.currentTraceId());
        return ResponseEntity.ok().headers(headers).body(body);
    }

    @Override
    public ResponseEntity<AuthSessionResult> selectTenant(SelectTenantRequest selectTenantRequest) {
        AuthService.SessionOutcome outcome = authService.selectTenant(
                WebRequestContext.bearerToken(), selectTenantRequest.getMembershipId(),
                WebRequestContext.clientIp(properties.getTrustedProxies()));
        return sessionResponse(outcome);
    }

    @Override
    public ResponseEntity<AuthSessionResult> refreshSession() {
        AuthService.SessionOutcome outcome = authService.refresh(WebRequestContext.cookie(properties.getCookieName()));
        return sessionResponse(outcome);
    }

    @Override
    public ResponseEntity<MessageResult> logout() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "未登录或登录已失效");
        }
        Jwt jwt = jwtAuthentication.getToken();
        authService.logout(AuthUser.from(jwt), jwt.getId(), jwt.getExpiresAt(),
                WebRequestContext.cookie(properties.getCookieName()));
        MessageResult body = new MessageResult("OK", "success", new MessageResponse("已退出登录"),
                TraceContext.currentTraceId());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearRefreshCookie().toString())
                .body(body);
    }

    private ResponseEntity<AuthSessionResult> sessionResponse(AuthService.SessionOutcome outcome) {
        AuthSessionResult body = new AuthSessionResult("OK", "success", outcome.session(),
                TraceContext.currentTraceId());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, buildRefreshCookie(outcome.refreshToken()).toString())
                .body(body);
    }

    private ResponseCookie buildRefreshCookie(String value) {
        return ResponseCookie.from(properties.getCookieName(), value)
                .httpOnly(true)
                .secure(properties.isCookieSecure())
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(properties.getRefreshTtl())
                .build();
    }

    private ResponseCookie clearRefreshCookie() {
        return ResponseCookie.from(properties.getCookieName(), "")
                .httpOnly(true)
                .secure(properties.isCookieSecure())
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(0)
                .build();
    }
}
