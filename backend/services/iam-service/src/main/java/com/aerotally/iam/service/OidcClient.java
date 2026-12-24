package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.iam.config.SsoProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal OIDC authorization-code client: token exchange and ID Token verification against the provider JWKS.
 */
@Component
public class OidcClient {

    private static final Logger log = LoggerFactory.getLogger(OidcClient.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, JwtDecoder> decoders = new ConcurrentHashMap<>();

    public OidcClient(RestClient.Builder builder, ObjectMapper objectMapper) {
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
    }

    public record Tokens(String idToken, String accessToken) {
    }

    public record Identity(String subject, String email, String displayName) {
    }

    public Tokens exchangeCode(SsoProperties.Provider provider, String redirectUri, String code, String codeVerifier) {
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("redirect_uri", redirectUri);
            form.add("client_id", provider.getClientId());
            if (provider.getClientSecret() != null && !provider.getClientSecret().isBlank()) {
                form.add("client_secret", provider.getClientSecret());
            }
            form.add("code_verifier", codeVerifier);
            String body = restClient.post()
                    .uri(provider.getTokenEndpoint())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(String.class);
            JsonNode json = objectMapper.readTree(body == null || body.isBlank() ? "{}" : body);
            String idToken = json.path("id_token").asText("");
            if (idToken.isBlank()) {
                throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录未返回身份令牌");
            }
            return new Tokens(idToken, json.path("access_token").asText(""));
        } catch (ApiException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("OIDC token exchange failed provider={} error={}", provider.getCode(), ex.getClass().getSimpleName());
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "单点登录服务暂不可用，请稍后重试");
        } catch (Exception ex) {
            log.warn("OIDC token response parse failed provider={} error={}", provider.getCode(), ex.getClass().getSimpleName());
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "单点登录服务暂不可用，请稍后重试");
        }
    }

    public Identity verifyIdToken(SsoProperties.Provider provider, String idToken, String expectedNonce) {
        Jwt jwt;
        try {
            JwtDecoder decoder = decoders.computeIfAbsent(provider.getJwksUri(),
                    uri -> NimbusJwtDecoder.withJwkSetUri(uri).build());
            jwt = decoder.decode(idToken);
        } catch (JwtException ex) {
            log.warn("OIDC ID token rejected provider={} reason={}", provider.getCode(), ex.getMessage());
            throw new ApiException(ErrorCode.UNAUTHORIZED, "单点登录身份令牌无效");
        } catch (RuntimeException ex) {
            log.warn("OIDC JWKS unavailable provider={} error={}", provider.getCode(), ex.getClass().getSimpleName());
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "单点登录服务暂不可用，请稍后重试");
        }

        if (!provider.getIssuer().equals(jwt.getClaimAsString("iss"))) {
            throw invalidToken("issuer");
        }
        List<String> audience = jwt.getAudience();
        if (audience == null || !audience.contains(provider.getClientId())) {
            throw invalidToken("audience");
        }
        String nonce = jwt.getClaimAsString("nonce");
        if (expectedNonce == null || !expectedNonce.equals(nonce)) {
            throw invalidToken("nonce");
        }
        Object emailVerified = jwt.getClaim("email_verified");
        if (Boolean.FALSE.equals(emailVerified)) {
            throw invalidToken("email_verified");
        }
        String email = jwt.getClaimAsString("email");
        String subject = jwt.getSubject();
        if (email == null || email.isBlank() || subject == null || subject.isBlank()) {
            throw invalidToken("claims");
        }
        String displayName = firstNonBlank(
                jwt.getClaimAsString("name"),
                jwt.getClaimAsString("preferred_username"),
                email);
        return new Identity(subject, email.trim().toLowerCase(Locale.ROOT), displayName);
    }

    private static ApiException invalidToken(String reason) {
        log.warn("OIDC ID token claim validation failed claim={}", reason);
        return new ApiException(ErrorCode.UNAUTHORIZED, "单点登录身份令牌无效");
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }
}
