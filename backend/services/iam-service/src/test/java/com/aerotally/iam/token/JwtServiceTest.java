package com.aerotally.iam.token;

import com.aerotally.common.security.jwt.JwtClaims;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.MembershipView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private JwtService jwtService;

    @BeforeEach
    void setUp() {
        AuthProperties properties = new AuthProperties();
        properties.setIssuer("at-iam");
        properties.setAudience("at-api");
        properties.setAccessTtl(Duration.ofMinutes(15));
        properties.setSelectionTtl(Duration.ofMinutes(5));
        jwtService = new JwtService(properties);
        jwtService.init();
    }

    @Test
    void issuesTenantAccessTokenWithTenantClaimsAndPermissions() {
        UserAccount user = user(2L, false);
        MembershipView membership = membership(1L, "demo", "ACTIVE", "TENANT_ADMIN");

        String token = jwtService.issueAccessToken(user, membership, List.of("flightplan:read", "fleet:read"));
        Jwt jwt = jwtService.accessTokenDecoder(null).decode(token);

        assertThat(jwt.getClaimAsString("iss")).isEqualTo("at-iam");
        assertThat(jwt.getAudience()).containsExactly("at-api");
        assertThat(jwt.getSubject()).isEqualTo("2");
        assertThat(jwt.getClaimAsString(JwtClaims.TENANT_CODE)).isEqualTo("demo");
        assertThat(jwt.<Number>getClaim(JwtClaims.TENANT_ID).longValue()).isEqualTo(1L);
        assertThat(jwt.<List<String>>getClaim(JwtClaims.ROLES)).containsExactly("TENANT_ADMIN");
        assertThat(jwt.<List<String>>getClaim(JwtClaims.PERMISSIONS)).containsExactly("flightplan:read", "fleet:read");
        assertThat(jwt.<Number>getClaim(JwtClaims.TOKEN_VERSION).intValue()).isEqualTo(1);
        assertThat(jwt.<Boolean>getClaim(JwtClaims.PLATFORM_ADMIN)).isFalse();
        assertThat(jwt.getId()).isNotBlank();
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(jwt.getHeaders()).containsEntry("kid", jwtService.keyId());
    }

    @Test
    void issuesPlatformAdminTokenWithoutTenantClaims() {
        UserAccount user = user(1L, true);
        String token = jwtService.issueAccessToken(user, null, List.of("tenant:manage"));
        Jwt jwt = jwtService.accessTokenDecoder(null).decode(token);

        assertThat(jwt.<Boolean>getClaim(JwtClaims.PLATFORM_ADMIN)).isTrue();
        assertThat(jwt.hasClaim(JwtClaims.TENANT_ID)).isFalse();
        assertThat(jwt.<List<String>>getClaim(JwtClaims.ROLES)).containsExactly("PLATFORM_ADMIN");
    }

    @Test
    void selectionTokenHasSelectionAudienceAndCannotBeUsedAsAccessToken() {
        JwtService.SelectionToken selection = jwtService.issueSelectionToken(5L, List.of(4L, 5L));

        assertThat(selection.jwtId()).isNotBlank();
        Jwt jwt = jwtService.decodeSelectionToken(selection.token());
        assertThat(jwt.getAudience()).containsExactly(JwtClaims.AUDIENCE_TENANT_SELECT);
        assertThat(jwt.getSubject()).isEqualTo("5");
        assertThat(jwt.<List<Number>>getClaim(JwtClaims.MEMBERSHIP_IDS))
                .extracting(Number::longValue).containsExactly(4L, 5L);
        assertThat(jwt.getId()).isEqualTo(selection.jwtId());

        JwtDecoder accessDecoder = jwtService.accessTokenDecoder(null);
        assertThatThrownBy(() -> accessDecoder.decode(selection.token())).isInstanceOf(JwtException.class);
    }

    @Test
    void revokedValidatorRejectsRevokedJti() {
        String token = jwtService.issueAccessToken(user(2L, false), membership(1L, "demo", "ACTIVE", "VIEWER"), List.of());
        JwtDecoder revoking = jwtService.accessTokenDecoder(JwtService.revokedValidator(jti -> true));
        JwtDecoder allowing = jwtService.accessTokenDecoder(JwtService.revokedValidator(jti -> false));

        assertThat(allowing.decode(token).getSubject()).isEqualTo("2");
        assertThatThrownBy(() -> revoking.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void jwksExposesSigningKeyMetadata() {
        String jwks = jwtService.jwksJson();

        assertThat(jwks).contains("\"kty\":\"RSA\"", "\"kid\":\"" + jwtService.keyId() + "\"",
                "\"alg\":\"RS256\"", "\"use\":\"sig\"", "\"n\":", "\"e\":");
        assertThat(jwtService.isEphemeral()).isTrue();
    }

    private UserAccount user(long id, boolean platformAdmin) {
        UserAccount user = new UserAccount();
        user.setId(id);
        user.setEmail("user" + id + "@demo.aero");
        user.setDisplayName("测试用户");
        user.setStatus("ACTIVE");
        user.setPlatformAdmin(platformAdmin);
        user.setTokenVersion(1);
        return user;
    }

    private MembershipView membership(long tenantId, String code, String status, String role) {
        MembershipView view = new MembershipView();
        view.setMembershipId(3L);
        view.setTenantId(tenantId);
        view.setTenantCode(code);
        view.setTenantName("云途航空");
        view.setTenantStatus(status);
        view.setRoleCode(role);
        return view;
    }
}
