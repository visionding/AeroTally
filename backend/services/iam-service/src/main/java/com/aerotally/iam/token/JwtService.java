package com.aerotally.iam.token;

import com.aerotally.common.security.jwt.JwtClaims;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.MembershipView;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Issues and validates RS256 tokens for iam-service itself.
 * <p>Resource servers validate via the JWKS endpoint; iam-service uses its own public key directly.</p>
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private static final String PLATFORM_ADMIN_ROLE = "PLATFORM_ADMIN";

    private final AuthProperties properties;
    private RSAPrivateKey privateKey;
    private RSAPublicKey publicKey;
    private String keyId;
    private RSAKey jwk;

    public JwtService(AuthProperties properties) {
        this.properties = properties;
    }

    public record SelectionToken(String token, String jwtId) {
    }

    @PostConstruct
    void init() {
        try {
            loadOrGenerateKeys();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to initialize JWT signing keys", ex);
        }
        this.keyId = computeKeyId(publicKey);
        this.jwk = new RSAKey.Builder(publicKey)
                .keyID(keyId)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
        log.info("JWT signing key ready (kid={}, ephemeral={})", keyId, isEphemeral());
    }

    private boolean ephemeral = true;

    public boolean isEphemeral() {
        return ephemeral;
    }

    public String keyId() {
        return keyId;
    }

    public String jwksJson() {
        return new JWKSet(jwk).toString();
    }

    public String issueAccessToken(UserAccount user, MembershipView membership, List<String> permissions) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getAccessTtl());
        JWTClaimsSet.Builder builder = baseClaims(String.valueOf(user.getId()), now, expiresAt, properties.getAudience())
                .claim(JwtClaims.TOKEN_VERSION, user.getTokenVersion() == null ? 1 : user.getTokenVersion())
                .claim(JwtClaims.PLATFORM_ADMIN, Boolean.TRUE.equals(user.getPlatformAdmin()));
        if (membership == null) {
            builder.claim(JwtClaims.ROLES, List.of(PLATFORM_ADMIN_ROLE))
                    .claim(JwtClaims.PERMISSIONS, permissions);
        } else {
            builder.claim(JwtClaims.TENANT_ID, membership.getTenantId())
                    .claim(JwtClaims.TENANT_CODE, membership.getTenantCode())
                    .claim(JwtClaims.ROLES, List.of(membership.getRoleCode()))
                    .claim(JwtClaims.PERMISSIONS, permissions);
        }
        return sign(builder.build());
    }

    /**
     * Issues a short-lived token for a tenant API key. Permissions are restricted to the key's scopes.
     */
    public String issueApiKeyToken(UserAccount user, MembershipView membership, List<String> scopes) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getAccessTtl());
        JWTClaimsSet claims = baseClaims(String.valueOf(user.getId()), now, expiresAt, properties.getAudience())
                .claim(JwtClaims.TOKEN_VERSION, user.getTokenVersion() == null ? 1 : user.getTokenVersion())
                .claim(JwtClaims.PLATFORM_ADMIN, false)
                .claim(JwtClaims.TENANT_ID, membership.getTenantId())
                .claim(JwtClaims.TENANT_CODE, membership.getTenantCode())
                .claim(JwtClaims.ROLES, List.of("API_CLIENT"))
                .claim(JwtClaims.PERMISSIONS, scopes)
                .build();
        return sign(claims);
    }

    public SelectionToken issueSelectionToken(long userId, List<Long> membershipIds) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(properties.getSelectionTtl());
        String jwtId = UUID.randomUUID().toString();
        JWTClaimsSet claims = baseClaims(String.valueOf(userId), now, expiresAt, JwtClaims.AUDIENCE_TENANT_SELECT)
                .jwtID(jwtId)
                .claim(JwtClaims.MEMBERSHIP_IDS, membershipIds)
                .build();
        return new SelectionToken(sign(claims), jwtId);
    }

    public Duration accessTtl() {
        return properties.getAccessTtl();
    }

    public Duration selectionTtl() {
        return properties.getSelectionTtl();
    }

    public JwtDecoder accessTokenDecoder(OAuth2TokenValidator<Jwt> extraValidator) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
        validators.add(JwtValidators.createDefaultWithIssuer(properties.getIssuer()));
        validators.add(audienceValidator(properties.getAudience()));
        if (extraValidator != null) {
            validators.add(extraValidator);
        }
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
        return decoder;
    }

    public Jwt decodeSelectionToken(String token) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(publicKey).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.getIssuer()),
                audienceValidator(JwtClaims.AUDIENCE_TENANT_SELECT)
        ));
        return decoder.decode(token);
    }

    public static OAuth2TokenValidator<Jwt> revokedValidator(java.util.function.Predicate<String> revoked) {
        return jwt -> {
            String jti = jwt.getId();
            if (jti != null && revoked.test(jti)) {
                return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token has been revoked", null));
            }
            return OAuth2TokenValidatorResult.success();
        };
    }

    private OAuth2TokenValidator<Jwt> audienceValidator(String expectedAudience) {
        return new JwtClaimValidator<>("aud",
                (Collection<String> audience) -> audience != null && audience.contains(expectedAudience));
    }

    private JWTClaimsSet.Builder baseClaims(String subject, Instant now, Instant expiresAt, String audience) {
        return new JWTClaimsSet.Builder()
                .issuer(properties.getIssuer())
                .audience(audience)
                .subject(subject)
                .issueTime(Date.from(now))
                .notBeforeTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString());
    }

    private String sign(JWTClaimsSet claims) {
        try {
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                    .keyID(keyId)
                    .type(JOSEObjectType.JWT)
                    .build();
            SignedJWT signedJwt = new SignedJWT(header, claims);
            signedJwt.sign(new RSASSASigner(privateKey));
            return signedJwt.serialize();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign JWT", ex);
        }
    }

    private void loadOrGenerateKeys() throws Exception {
        String path = properties.getPrivateKeyPath();
        if (path != null && !path.isBlank()) {
            Path keyFile = Path.of(path);
            if (!Files.isRegularFile(keyFile)) {
                throw new IllegalStateException("JWT private key not found: " + keyFile.toAbsolutePath());
            }
            byte[] pem = Files.readAllBytes(keyFile);
            RSAPrivateKey loadedPrivate = parsePrivateKey(pem);
            if (!(loadedPrivate instanceof RSAPrivateCrtKey crtKey)) {
                throw new IllegalStateException("JWT private key must be an RSA PKCS#8 private key");
            }
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            this.privateKey = loadedPrivate;
            this.publicKey = (RSAPublicKey) keyFactory.generatePublic(
                    new RSAPublicKeySpec(crtKey.getModulus(), crtKey.getPublicExponent()));
            this.ephemeral = false;
            return;
        }
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();
        this.privateKey = (RSAPrivateKey) pair.getPrivate();
        this.publicKey = (RSAPublicKey) pair.getPublic();
        this.ephemeral = true;
        log.warn("aerotally.auth.private-key-path is empty; generated an ephemeral RSA key. "
                + "Access tokens become invalid after restart (dev only).");
    }

    private RSAPrivateKey parsePrivateKey(byte[] pem) throws Exception {
        String content = new String(pem, StandardCharsets.US_ASCII)
                .replaceAll("-----BEGIN [A-Z ]+-----", "")
                .replaceAll("-----END [A-Z ]+-----", "")
                .replaceAll("\\s", "");
        byte[] der = Base64.getDecoder().decode(content);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        return (RSAPrivateKey) keyFactory.generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private String computeKeyId(RSAPublicKey key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
