package com.aerotally.iam.web;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.trace.TraceContext;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.config.SsoProperties;
import com.aerotally.iam.generated.api.SsoApi;
import com.aerotally.iam.generated.model.LoginResult;
import com.aerotally.iam.generated.model.SsoProviderList;
import com.aerotally.iam.generated.model.SsoProviderListResult;
import com.aerotally.iam.generated.model.SsoStartResult;
import com.aerotally.iam.service.AuthService;
import com.aerotally.iam.service.SsoService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
public class SsoController implements SsoApi {

    private static final Logger log = LoggerFactory.getLogger(SsoController.class);
    private static final String TICKET_COOKIE = "sso_ticket";
    private static final String TICKET_PATH = "/api/v1/auth/sso";

    private final SsoService ssoService;
    private final AuthProperties authProperties;
    private final SsoProperties ssoProperties;

    public SsoController(SsoService ssoService, AuthProperties authProperties, SsoProperties ssoProperties) {
        this.ssoService = ssoService;
        this.authProperties = authProperties;
        this.ssoProperties = ssoProperties;
    }

    @Override
    public ResponseEntity<SsoProviderListResult> listSsoProviders() {
        SsoProviderListResult body = new SsoProviderListResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(new SsoProviderList().providers(ssoService.listProviders()));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<SsoStartResult> startSsoLogin(String providerCode) {
        SsoStartResult body = new SsoStartResult();
        body.setCode("OK");
        body.setMessage("success");
        body.setData(ssoService.start(providerCode));
        body.setTraceId(TraceContext.currentTraceId());
        return ResponseEntity.ok(body);
    }

    @Override
    public ResponseEntity<Void> ssoCallback(String providerCode, String code, String state, String error) {
        String clientIp = WebRequestContext.clientIp(authProperties.getTrustedProxies());
        try {
            SsoService.CallbackResult result = ssoService.callback(providerCode, code, state, error, clientIp);
            ResponseCookie ticket = ResponseCookie.from(TICKET_COOKIE, result.ticket())
                    .httpOnly(true)
                    .secure(authProperties.isCookieSecure())
                    .sameSite("Lax")
                    .path(TICKET_PATH)
                    .maxAge(ssoProperties.getTicketTtl())
                    .build();
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(result.redirectUrl()))
                    .header(HttpHeaders.SET_COOKIE, ticket.toString())
                    .build();
        } catch (ApiException ex) {
            return redirectFailure(ex.errorCode().code());
        } catch (RuntimeException ex) {
            log.warn("OIDC callback failed provider={} error={}", providerCode, ex.getClass().getSimpleName());
            return redirectFailure(ErrorCode.SERVICE_UNAVAILABLE.code());
        }
    }

    @Override
    public ResponseEntity<LoginResult> exchangeSsoSession() {
        String clientIp = WebRequestContext.clientIp(authProperties.getTrustedProxies());
        AuthService.LoginOutcome outcome = ssoService.exchange(
                WebRequestContext.cookie(TICKET_COOKIE), clientIp);
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.SET_COOKIE, clearTicketCookie().toString());
        if (outcome.refreshToken() != null) {
            headers.add(HttpHeaders.SET_COOKIE, buildRefreshCookie(outcome.refreshToken()).toString());
        }
        LoginResult body = new LoginResult("OK", "success", outcome.response(), TraceContext.currentTraceId());
        return ResponseEntity.ok().headers(headers).body(body);
    }

    private ResponseEntity<Void> redirectFailure(String reason) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(ssoService.failureRedirect(reason)))
                .header(HttpHeaders.SET_COOKIE, clearTicketCookie().toString())
                .build();
    }

    private ResponseCookie buildRefreshCookie(String value) {
        return ResponseCookie.from(authProperties.getCookieName(), value)
                .httpOnly(true)
                .secure(authProperties.isCookieSecure())
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(authProperties.getRefreshTtl())
                .build();
    }

    private ResponseCookie clearTicketCookie() {
        return ResponseCookie.from(TICKET_COOKIE, "")
                .httpOnly(true)
                .secure(authProperties.isCookieSecure())
                .sameSite("Lax")
                .path(TICKET_PATH)
                .maxAge(0)
                .build();
    }
}
