package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.iam.config.SsoProperties;
import com.aerotally.iam.generated.model.SsoProvider;
import com.aerotally.iam.generated.model.SsoStart;
import com.aerotally.iam.token.SsoFlowStore;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

/**
 * OIDC authorization-code + PKCE login orchestration with one-time state and SPA exchange tickets.
 */
@Service
public class SsoService {

    private final SsoProperties properties;
    private final SsoFlowStore flowStore;
    private final OidcClient oidcClient;
    private final AuthService authService;
    private final SecureRandom secureRandom = new SecureRandom();

    public SsoService(SsoProperties properties, SsoFlowStore flowStore,
                      OidcClient oidcClient, AuthService authService) {
        this.properties = properties;
        this.flowStore = flowStore;
        this.oidcClient = oidcClient;
        this.authService = authService;
    }

    public record CallbackResult(String redirectUrl, String ticket) {
    }

    public List<SsoProvider> listProviders() {
        return properties.getProviders().stream()
                .filter(SsoService::usable)
                .map(provider -> new SsoProvider().code(provider.getCode()).name(provider.getName()))
                .toList();
    }

    public SsoStart start(String providerCode) {
        SsoProperties.Provider provider = requireProvider(providerCode);
        String state = randomToken();
        String nonce = randomToken();
        String verifier = randomToken();
        String redirectUri = redirectUri(provider);
        flowStore.storeAuthorization(state, new SsoFlowStore.Authorization(
                provider.getCode(), nonce, verifier), properties.getStateTtl());

        String authorizationUrl = UriComponentsBuilder.fromUriString(provider.getAuthorizationEndpoint())
                .queryParam("response_type", "code")
                .queryParam("client_id", provider.getClientId())
                .queryParam("redirect_uri", redirectUri)
                .queryParam("scope", provider.getScopes() == null || provider.getScopes().isBlank()
                        ? "openid profile email" : provider.getScopes())
                .queryParam("state", state)
                .queryParam("nonce", nonce)
                .queryParam("code_challenge", codeChallenge(verifier))
                .queryParam("code_challenge_method", "S256")
                .build()
                .encode()
                .toUriString();
        return new SsoStart().authorizationUrl(java.net.URI.create(authorizationUrl));
    }

    public CallbackResult callback(String providerCode, String code, String state, String error, String clientIp) {
        SsoProperties.Provider provider = requireProvider(providerCode);
        if (error != null && !error.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录被取消或拒绝");
        }
        if (state == null || state.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录状态无效或已过期");
        }
        SsoFlowStore.Authorization authorization = flowStore.consumeAuthorization(state);
        if (authorization == null || !Objects.equals(provider.getCode(), authorization.providerCode())) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录状态无效或已过期");
        }
        if (code == null || code.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录授权码缺失");
        }
        String redirectUri = redirectUri(provider);
        OidcClient.Tokens tokens = oidcClient.exchangeCode(provider, redirectUri, code, authorization.codeVerifier());
        OidcClient.Identity identity = oidcClient.verifyIdToken(provider, tokens.idToken(), authorization.nonce());
        String ticket = randomToken();
        flowStore.storeTicket(ticket, new SsoFlowStore.Ticket(identity.email(), provider.getCode()),
                properties.getTicketTtl());
        return new CallbackResult(properties.getSuccessUrl(), ticket);
    }

    public AuthService.LoginOutcome exchange(String ticket, String clientIp) {
        if (ticket == null || ticket.isBlank()) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录会话无效或已过期，请重新登录");
        }
        SsoFlowStore.Ticket value = flowStore.consumeTicket(ticket);
        if (value == null) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录会话无效或已过期，请重新登录");
        }
        return authService.ssoLogin(value.email(), value.providerCode(), clientIp);
    }

    public String failureRedirect(String reason) {
        return UriComponentsBuilder.fromUriString(properties.getFailureUrl())
                .queryParam("ssoError", reason == null || reason.isBlank() ? "SSO_FAILED" : reason)
                .build()
                .encode()
                .toUriString();
    }

    private SsoProperties.Provider requireProvider(String providerCode) {
        if (providerCode == null || providerCode.isBlank()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "单点登录提供商不存在或未启用");
        }
        return properties.getProviders().stream()
                .filter(SsoService::usable)
                .filter(provider -> providerCode.equals(provider.getCode()))
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "单点登录提供商不存在或未启用"));
    }

    private String redirectUri(SsoProperties.Provider provider) {
        if (provider.getRedirectUri() != null && !provider.getRedirectUri().isBlank()) {
            return provider.getRedirectUri().trim();
        }
        String base = properties.getCallbackBaseUrl() == null ? "" : properties.getCallbackBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/api/v1/auth/sso/" + provider.getCode() + "/callback";
    }

    private static boolean usable(SsoProperties.Provider provider) {
        return provider != null
                && provider.isEnabled()
                && notBlank(provider.getCode())
                && notBlank(provider.getName())
                && notBlank(provider.getIssuer())
                && notBlank(provider.getAuthorizationEndpoint())
                && notBlank(provider.getTokenEndpoint())
                && notBlank(provider.getJwksUri())
                && notBlank(provider.getClientId());
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String codeChallenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
