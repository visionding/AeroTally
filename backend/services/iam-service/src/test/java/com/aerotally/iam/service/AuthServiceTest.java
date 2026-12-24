package com.aerotally.iam.service;

import com.aerotally.common.core.error.ApiException;
import com.aerotally.common.core.error.ErrorCode;
import com.aerotally.common.core.id.PublicId;
import com.aerotally.common.security.auth.AuthUser;
import com.aerotally.common.security.jwt.JwtClaims;
import com.aerotally.iam.config.AuthProperties;
import com.aerotally.iam.domain.entity.RefreshToken;
import com.aerotally.iam.domain.entity.UserAccount;
import com.aerotally.iam.domain.mapper.MembershipView;
import com.aerotally.iam.domain.mapper.PermissionMapper;
import com.aerotally.iam.domain.mapper.TenantMemberMapper;
import com.aerotally.iam.domain.mapper.UserAccountMapper;
import com.aerotally.iam.generated.model.AuthSession;
import com.aerotally.iam.generated.model.LoginResponse;
import com.aerotally.iam.token.JwtService;
import com.aerotally.iam.token.LoginAttemptService;
import com.aerotally.iam.token.RefreshTokenService;
import com.aerotally.iam.token.RevocationStore;
import com.aerotally.iam.token.SelectionTokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private UserAccountMapper userAccountMapper;
    private TenantMemberMapper tenantMemberMapper;
    private PermissionMapper permissionMapper;
    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private RefreshTokenService refreshTokenService;
    private SelectionTokenStore selectionTokenStore;
    private RevocationStore revocationStore;
    private LoginAttemptService loginAttemptService;
    private AuditLogService auditLogService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userAccountMapper = mock(UserAccountMapper.class);
        tenantMemberMapper = mock(TenantMemberMapper.class);
        permissionMapper = mock(PermissionMapper.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = mock(JwtService.class);
        refreshTokenService = mock(RefreshTokenService.class);
        selectionTokenStore = mock(SelectionTokenStore.class);
        revocationStore = mock(RevocationStore.class);
        loginAttemptService = mock(LoginAttemptService.class);
        auditLogService = mock(AuditLogService.class);
        AuthProperties properties = new AuthProperties();
        authService = new AuthService(userAccountMapper, tenantMemberMapper, permissionMapper, passwordEncoder,
                jwtService, refreshTokenService, selectionTokenStore, revocationStore, loginAttemptService, properties,
                auditLogService);

        when(loginAttemptService.lockRemainingMinutes(anyString(), anyString())).thenReturn(Optional.empty());
        when(jwtService.accessTtl()).thenReturn(Duration.ofMinutes(15));
        when(jwtService.selectionTtl()).thenReturn(Duration.ofMinutes(5));
    }

    @Test
    void singleTenantLoginIssuesAccessAndRefreshTokens() {
        UserAccount user = user(2L, false);
        MembershipView membership = membership(4L, 1L, "demo", "ACTIVE", "TENANT_ADMIN");
        when(userAccountMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Demo@1234", "hash")).thenReturn(true);
        when(tenantMemberMapper.findActiveMemberships(2L)).thenReturn(List.of(membership));
        when(permissionMapper.findCodesByRoleCode("TENANT_ADMIN")).thenReturn(List.of("flightplan:read"));
        when(jwtService.issueAccessToken(eq(user), eq(membership), eq(List.of("flightplan:read")))).thenReturn("access-1");
        when(refreshTokenService.issue(2L, 1L, 4L)).thenReturn(new RefreshTokenService.Issued("refresh-1", new RefreshToken()));

        AuthService.LoginOutcome outcome = authService.login(" Admin@Demo.Aero ", "Demo@1234", null, "1.2.3.4");

        assertThat(outcome.refreshToken()).isEqualTo("refresh-1");
        assertThat(outcome.response().getRequiresTenantSelection()).isFalse();
        assertThat(outcome.response().getAccessToken()).isEqualTo("access-1");
        assertThat(outcome.response().getExpiresIn()).isEqualTo(900L);
        assertThat(outcome.response().getMe().getTenant().getCode()).isEqualTo("demo");
        assertThat(outcome.response().getMe().getUser().getId()).isEqualTo("usr_2");
        verify(loginAttemptService).clear("admin@demo.aero", "1.2.3.4");
    }

    @Test
    void unknownEmailStillPerformsPasswordComparisonAndRecordsFailure() {
        when(userAccountMapper.selectOne(any())).thenReturn(null);
        when(passwordEncoder.matches("bad", AuthService.DUMMY_BCRYPT_HASH)).thenReturn(false);

        assertThatThrownBy(() -> authService.login("nobody@demo.aero", "bad", null, "1.2.3.4"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
        verify(passwordEncoder).matches("bad", AuthService.DUMMY_BCRYPT_HASH);
        verify(loginAttemptService).recordFailure("nobody@demo.aero", "1.2.3.4");
        assertThat(new BCryptPasswordEncoder().matches("unused", AuthService.DUMMY_BCRYPT_HASH)).isFalse();
    }

    @Test
    void wrongPasswordRecordsFailure() {
        UserAccount user = user(2L, false);
        when(userAccountMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("bad", "hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.login("admin@demo.aero", "bad", null, "1.2.3.4"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.INVALID_CREDENTIALS);
        verify(loginAttemptService).recordFailure("admin@demo.aero", "1.2.3.4");
    }

    @Test
    void lockedAccountIsRejectedBeforePasswordCheck() {
        when(loginAttemptService.lockRemainingMinutes("admin@demo.aero", "1.2.3.4")).thenReturn(Optional.of(9L));

        assertThatThrownBy(() -> authService.login("admin@demo.aero", "Demo@1234", null, "1.2.3.4"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("9")
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.ACCOUNT_LOCKED);
        verify(userAccountMapper, never()).selectOne(any());
    }

    @Test
    void multiTenantLoginReturnsSelectionTokenWithoutRefresh() {
        UserAccount user = user(5L, false);
        MembershipView demo = membership(4L, 1L, "demo", "ACTIVE", "DISPATCHER");
        MembershipView north = membership(5L, 2L, "north", "ACTIVE", "VIEWER");
        when(userAccountMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Demo@1234", "hash")).thenReturn(true);
        when(tenantMemberMapper.findActiveMemberships(5L)).thenReturn(List.of(demo, north));
        when(jwtService.issueSelectionToken(5L, List.of(4L, 5L)))
                .thenReturn(new JwtService.SelectionToken("selection-jwt", "sel-jti"));

        AuthService.LoginOutcome outcome = authService.login("multi@demo.aero", "Demo@1234", null, "1.2.3.4");

        assertThat(outcome.refreshToken()).isNull();
        assertThat(outcome.response().getRequiresTenantSelection()).isTrue();
        assertThat(outcome.response().getSelectionToken()).isEqualTo("selection-jwt");
        assertThat(outcome.response().getAccessToken()).isNull();
        assertThat(outcome.response().getTenants()).hasSize(2);
        assertThat(outcome.response().getTenants().get(0).getMembershipId()).isEqualTo("tm_4");
        verify(selectionTokenStore).store("sel-jti", Duration.ofMinutes(5));
        verify(refreshTokenService, never()).issue(anyLong(), any(), any());
    }

    @Test
    void explicitUnknownTenantCodeIsRejected() {
        UserAccount user = user(5L, false);
        when(userAccountMapper.selectOne(any())).thenReturn(user);
        when(passwordEncoder.matches("Demo@1234", "hash")).thenReturn(true);
        when(tenantMemberMapper.findActiveMemberships(5L))
                .thenReturn(List.of(membership(4L, 1L, "demo", "ACTIVE", "DISPATCHER")));

        assertThatThrownBy(() -> authService.login("multi@demo.aero", "Demo@1234", "nope", "1.2.3.4"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.TENANT_DISABLED);
    }

    @Test
    void selectTenantConsumesSelectionTokenAndIssuesSession() {
        String rawSelection = "selection-jwt";
        MembershipView demo = membership(4L, 1L, "demo", "ACTIVE", "DISPATCHER");
        UserAccount user = user(5L, false);
        Jwt selectionJwt = Jwt.withTokenValue(rawSelection)
                .header("alg", "RS256")
                .subject("5")
                .audience(List.of(JwtClaims.AUDIENCE_TENANT_SELECT))
                .claim(JwtClaims.MEMBERSHIP_IDS, List.of(4, 5))
                .jti("sel-jti")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        when(jwtService.decodeSelectionToken(rawSelection)).thenReturn(selectionJwt);
        when(userAccountMapper.selectById(5L)).thenReturn(user);
        when(tenantMemberMapper.findActiveMemberships(5L)).thenReturn(List.of(demo));
        when(selectionTokenStore.consume("sel-jti")).thenReturn(true);
        when(permissionMapper.findCodesByRoleCode("DISPATCHER")).thenReturn(List.of("flightplan:create"));
        when(jwtService.issueAccessToken(eq(user), eq(demo), eq(List.of("flightplan:create")))).thenReturn("access-2");
        when(refreshTokenService.issue(5L, 1L, 4L)).thenReturn(new RefreshTokenService.Issued("refresh-2", new RefreshToken()));

        String membershipId = PublicId.encode("tm", 4L);
        AuthService.SessionOutcome outcome = authService.selectTenant(rawSelection, membershipId);

        assertThat(membershipId).isEqualTo("tm_4");
        assertThat(outcome.refreshToken()).isEqualTo("refresh-2");
        assertThat(outcome.session().getAccessToken()).isEqualTo("access-2");
        assertThat(outcome.session().getMe().getTenant().getCode()).isEqualTo("demo");
        assertThat(outcome.session().getMe().getRoles()).containsExactly("DISPATCHER");
    }

    @Test
    void selectTenantFailsWhenTokenAlreadyConsumed() {
        String rawSelection = "selection-jwt";
        MembershipView demo = membership(4L, 1L, "demo", "ACTIVE", "DISPATCHER");
        Jwt selectionJwt = Jwt.withTokenValue(rawSelection)
                .header("alg", "RS256")
                .subject("5")
                .audience(List.of(JwtClaims.AUDIENCE_TENANT_SELECT))
                .claim(JwtClaims.MEMBERSHIP_IDS, List.of(4, 5))
                .jti("sel-jti")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        when(jwtService.decodeSelectionToken(rawSelection)).thenReturn(selectionJwt);
        when(userAccountMapper.selectById(5L)).thenReturn(user(5L, false));
        when(tenantMemberMapper.findActiveMemberships(5L)).thenReturn(List.of(demo));
        when(selectionTokenStore.consume("sel-jti")).thenReturn(false);

        assertThatThrownBy(() -> authService.selectTenant(rawSelection, PublicId.encode("tm", 4L)))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        verify(refreshTokenService, never()).issue(anyLong(), any(), any());
    }

    @Test
    void selectTenantRejectsMembershipOutsideToken() {
        String rawSelection = "selection-jwt";
        Jwt selectionJwt = Jwt.withTokenValue(rawSelection)
                .header("alg", "RS256")
                .subject("5")
                .audience(List.of(JwtClaims.AUDIENCE_TENANT_SELECT))
                .claim(JwtClaims.MEMBERSHIP_IDS, List.of(4))
                .jti("sel-jti")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        when(jwtService.decodeSelectionToken(rawSelection)).thenReturn(selectionJwt);

        assertThatThrownBy(() -> authService.selectTenant(rawSelection, PublicId.encode("tm", 5L)))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).errorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
        verify(selectionTokenStore, never()).consume(anyString());
    }

    @Test
    void refreshRotationReissuesAccessAndRefresh() {
        MembershipView demo = membership(4L, 1L, "demo", "ACTIVE", "DISPATCHER");
        UserAccount user = user(5L, false);
        when(refreshTokenService.rotate("old-refresh"))
                .thenReturn(new RefreshTokenService.Rotation("new-refresh", 5L, 1L, 4L));
        when(userAccountMapper.selectById(5L)).thenReturn(user);
        when(tenantMemberMapper.findActiveMemberships(5L)).thenReturn(List.of(demo));
        when(permissionMapper.findCodesByRoleCode("DISPATCHER")).thenReturn(List.of("flightplan:create"));
        when(jwtService.issueAccessToken(user, demo, List.of("flightplan:create"))).thenReturn("access-3");

        AuthService.SessionOutcome outcome = authService.refresh("old-refresh");

        assertThat(outcome.refreshToken()).isEqualTo("new-refresh");
        assertThat(outcome.session().getAccessToken()).isEqualTo("access-3");
        assertThat(outcome.session().getMe().getTenant().getId()).isEqualTo("tn_1");
    }

    @Test
    void logoutRevokesJtiAndRefreshFamily() {
        Instant expiresAt = Instant.now().plusSeconds(600);
        AuthUser authUser = new AuthUser(2L, 1L, "demo", List.of("TENANT_ADMIN"), List.of("flightplan:read"), false);

        authService.logout(authUser, "jti-1", expiresAt, "refresh-raw");

        verify(revocationStore).revoke(eq("jti-1"), any(Duration.class));
        verify(refreshTokenService).revokeByRaw("refresh-raw");
    }

    private UserAccount user(long id, boolean platformAdmin) {
        UserAccount user = new UserAccount();
        user.setId(id);
        user.setEmail("user" + id + "@demo.aero");
        user.setPasswordHash("hash");
        user.setDisplayName("测试用户");
        user.setStatus("ACTIVE");
        user.setPlatformAdmin(platformAdmin);
        user.setTokenVersion(1);
        return user;
    }

    private MembershipView membership(long membershipId, long tenantId, String tenantCode, String status, String role) {
        MembershipView view = new MembershipView();
        view.setMembershipId(membershipId);
        view.setTenantId(tenantId);
        view.setTenantCode(tenantCode);
        view.setTenantName("租户" + tenantCode);
        view.setTenantStatus(status);
        view.setRoleCode(role);
        return view;
    }
}
