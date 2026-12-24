package com.aerotally.iam.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamInvitationApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private static RequestPostProcessor tenantJwt(long userId, long tenantId, List<String> permissions) {
        return jwt().jwt(j -> j.subject(String.valueOf(userId))
                        .claim("tenantId", tenantId)
                        .claim("tenantCode", tenantId == 1 ? "demo" : "north")
                        .claim("roles", List.of("TENANT_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private JsonNode createInvitation(List<String> permissions, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/team/invitations")
                        .with(tenantJwt(2, 1, permissions))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    @Test
    void invitationCanBeAcceptedWithPasswordAndCreatesAnActiveMember() throws Exception {
        List<String> manage = List.of("team:read", "team:manage");

        mockMvc.perform(get("/api/v1/team/invitations")
                        .with(tenantJwt(4, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(post("/api/v1/team/invitations")
                        .with(tenantJwt(4, 1, List.of("team:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"invitee@demo.aero","displayName":"受邀同事","roleCode":"DISPATCHER"}
                                """))
                .andExpect(status().isForbidden());

        JsonNode created = createInvitation(manage, """
                {"email":"Invitee@Demo.Aero","displayName":" 受邀同事 ","roleCode":"DISPATCHER"}
                """);
        String invitationId = created.path("invitation").path("id").asText();
        String inviteToken = created.path("inviteToken").asText();
        assertThat(invitationId).startsWith("inv_");
        assertThat(inviteToken).startsWith("atl_inv_").hasSizeGreaterThan(40);
        assertThat(created.path("invitation").path("email").asText()).isEqualTo("invitee@demo.aero");
        assertThat(created.path("invitation").path("displayName").asText()).isEqualTo("受邀同事");
        assertThat(created.path("invitation").path("roleCode").asText()).isEqualTo("DISPATCHER");
        assertThat(created.path("invitation").path("roleName").asText()).isEqualTo("签派员");
        assertThat(created.path("invitation").path("status").asText()).isEqualTo("PENDING");
        assertThat(created.path("emailDelivery").asText()).isEqualTo("DISABLED");
        assertThat(OffsetDateTime.parse(created.path("invitation").path("expiresAt").asText()))
                .isAfter(OffsetDateTime.now(ZoneOffset.UTC).plusDays(6))
                .isBefore(OffsetDateTime.now(ZoneOffset.UTC).plusDays(8));

        // Only the SHA-256 hash is persisted; the raw token never appears in the database.
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT token_hash FROM team_invitation WHERE email = 'invitee@demo.aero'", String.class);
        assertThat(storedHash).isEqualTo(sha256Hex(inviteToken)).isNotEqualTo(inviteToken);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM team_invitation WHERE token_hash = ?", Integer.class, inviteToken)).isZero();

        // Duplicate pending invitation and existing account are rejected.
        mockMvc.perform(post("/api/v1/team/invitations")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"invitee@demo.aero","displayName":"重复邀请","roleCode":"VIEWER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mockMvc.perform(post("/api/v1/team/invitations")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@demo.aero","displayName":"已有账号","roleCode":"VIEWER"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(get("/api/v1/team/invitations").with(tenantJwt(3, 1, List.of("team:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].id").value(invitationId))
                .andExpect(jsonPath("$.data.items[0].status").value("PENDING"));
        // Another tenant cannot see or revoke the invitation.
        mockMvc.perform(get("/api/v1/team/invitations").with(tenantJwt(5, 2, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));
        mockMvc.perform(post("/api/v1/team/invitations/" + invitationId + "/revoke")
                        .with(tenantJwt(5, 2, manage)))
                .andExpect(status().isNotFound());

        // Weak/invalid passwords and unknown tokens are rejected before consuming the invitation.
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"short"}
                                """.formatted(inviteToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"onlyletters"}
                                """.formatted(inviteToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details[0].field").value("password"));
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"atl_inv_this_token_does_not_exist_123456","password":"StrongPass1"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // Public accept endpoint does not require a JWT and creates the user + active membership.
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"StrongPass1"}
                                """.formatted(inviteToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("invitee@demo.aero"))
                .andExpect(jsonPath("$.data.tenantCode").value("demo"))
                .andExpect(jsonPath("$.data.message", containsString("登录")));

        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM user_account WHERE email = 'invitee@demo.aero'", String.class);
        assertThat(passwordHash).isNotEqualTo("StrongPass1");
        assertThat(passwordEncoder.matches("StrongPass1", passwordHash)).isTrue();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT m.status
                FROM tenant_member m
                JOIN user_account u ON u.id = m.user_id
                WHERE u.email = 'invitee@demo.aero' AND m.tenant_id = 1
                """, String.class)).isEqualTo("ACTIVE");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT r.code
                FROM tenant_member m
                JOIN user_account u ON u.id = m.user_id
                JOIN role r ON r.id = m.role_id
                WHERE u.email = 'invitee@demo.aero' AND m.tenant_id = 1
                """, String.class)).isEqualTo("DISPATCHER");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM team_invitation WHERE email = 'invitee@demo.aero'", String.class))
                .isEqualTo("ACCEPTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT accepted_at FROM team_invitation WHERE email = 'invitee@demo.aero'",
                OffsetDateTime.class)).isNotNull();

        // Single-use token and newly created account can log in.
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"AnotherPass1"}
                                """.formatted(inviteToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"invitee@demo.aero","password":"StrongPass1","tenantCode":"demo"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiresTenantSelection").value(false))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.me.user.email").value("invitee@demo.aero"))
                .andExpect(jsonPath("$.data.me.roles[0]").value("DISPATCHER"));
    }

    @Test
    void revokeAndExpiryMakeInvitationsUnusable() throws Exception {
        List<String> manage = List.of("team:read", "team:manage");

        JsonNode first = createInvitation(manage, """
                {"email":"revoked@demo.aero","displayName":"待撤销","roleCode":"VIEWER"}
                """);
        String firstId = first.path("invitation").path("id").asText();
        String firstToken = first.path("inviteToken").asText();

        mockMvc.perform(post("/api/v1/team/invitations/" + firstId + "/revoke")
                        .with(tenantJwt(2, 1, List.of("team:read"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/team/invitations/" + firstId + "/revoke")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(firstId))
                .andExpect(jsonPath("$.data.status").value("REVOKED"));
        mockMvc.perform(post("/api/v1/team/invitations/" + firstId + "/revoke")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"StrongPass1"}
                                """.formatted(firstToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("撤销")));

        JsonNode second = createInvitation(manage, """
                {"email":"expired@demo.aero","displayName":"待过期","roleCode":"VIEWER"}
                """);
        String secondId = second.path("invitation").path("id").asText();
        String secondToken = second.path("inviteToken").asText();
        jdbcTemplate.update("UPDATE team_invitation SET expires_at = ? WHERE email = ?",
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(5), "expired@demo.aero");

        mockMvc.perform(get("/api/v1/team/invitations").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.id == '%s')].status".formatted(secondId))
                        .value("EXPIRED"));
        mockMvc.perform(post("/api/v1/auth/accept-invitation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"%s","password":"StrongPass1"}
                                """.formatted(secondToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("过期")));
        mockMvc.perform(post("/api/v1/team/invitations/" + secondId + "/revoke")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("过期")));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM team_invitation WHERE email = 'expired@demo.aero'", String.class))
                .isEqualTo("EXPIRED");
        mockMvc.perform(post("/api/v1/team/invitations/inv_bad/revoke")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isBadRequest());
    }
}
