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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("memory")
@Transactional
class IamSettingsApiTest {

    private static final List<String> PLATFORM_PERMISSIONS = List.of("setting:manage");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private static RequestPostProcessor platformJwt() {
        return jwt().jwt(j -> j.subject("1")
                        .claim("roles", List.of("PLATFORM_ADMIN"))
                        .claim("permissions", PLATFORM_PERMISSIONS)
                        .claim("isPlatformAdmin", true))
                .authorities(PLATFORM_PERMISSIONS.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    private static RequestPostProcessor tenantJwt(List<String> permissions) {
        return jwt().jwt(j -> j.subject("2")
                        .claim("tenantId", 1L)
                        .claim("tenantCode", "demo")
                        .claim("roles", List.of("TENANT_ADMIN"))
                        .claim("permissions", permissions)
                        .claim("isPlatformAdmin", false))
                .authorities(permissions.stream()
                        .map(p -> (GrantedAuthority) new SimpleGrantedAuthority(p))
                        .toList());
    }

    @Test
    void settingsCanBeReadUpdatedAndAreAudited() throws Exception {
        mockMvc.perform(get("/api/v1/settings"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/settings")
                        .with(tenantJwt(List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/v1/settings").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.defaultAlternateRadiusNm").value(200))
                .andExpect(jsonPath("$.data.announcement").value(""))
                .andExpect(jsonPath("$.data.demoBannerEnabled").value(true))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty());

        MvcResult updateResult = mockMvc.perform(put("/api/v1/settings")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "defaultAlternateRadiusNm": 300,
                                  "announcement": "  演示环境公告：数据仅供演示  ",
                                  "demoBannerEnabled": false
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.defaultAlternateRadiusNm").value(300))
                .andExpect(jsonPath("$.data.announcement").value("演示环境公告：数据仅供演示"))
                .andExpect(jsonPath("$.data.demoBannerEnabled").value(false))
                .andExpect(jsonPath("$.data.updatedBy").value("usr_1"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andReturn();
        JsonNode data = objectMapper.readTree(updateResult.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        assertThat(data.path("updatedAt").asText()).isNotBlank();

        mockMvc.perform(get("/api/v1/settings").with(platformJwt()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultAlternateRadiusNm").value(300))
                .andExpect(jsonPath("$.data.announcement").value("演示环境公告：数据仅供演示"))
                .andExpect(jsonPath("$.data.demoBannerEnabled").value(false))
                .andExpect(jsonPath("$.data.updatedBy").value("usr_1"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT default_alternate_radius_nm FROM system_setting WHERE id = 1", Integer.class))
                .isEqualTo(300);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT updated_by FROM system_setting WHERE id = 1", Long.class)).isEqualTo(1L);
        String detail = jdbcTemplate.queryForObject(
                "SELECT CAST(detail AS VARCHAR) FROM audit_log WHERE action = 'settings.updated'", String.class);
        assertThat(detail).contains("\"defaultAlternateRadiusNm\":300")
                .contains("\"demoBannerEnabled\":false")
                .contains("\"announcementChanged\":true");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT actor_id FROM audit_log WHERE action = 'settings.updated'", Long.class)).isEqualTo(1L);
    }

    @Test
    void settingsUpdateRejectsInvalidValuesWithoutPersisting() throws Exception {
        mockMvc.perform(put("/api/v1/settings")
                        .with(tenantJwt(List.of("flightplan:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"defaultAlternateRadiusNm": 250, "announcement": "", "demoBannerEnabled": true}
                                """))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/settings")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"defaultAlternateRadiusNm": 49, "announcement": "", "demoBannerEnabled": true}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("defaultAlternateRadiusNm"));

        mockMvc.perform(put("/api/v1/settings")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"defaultAlternateRadiusNm\": 250, \"announcement\": \""
                                + "a".repeat(501) + "\", \"demoBannerEnabled\": true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details[0].field").value("announcement"));

        mockMvc.perform(put("/api/v1/settings")
                        .with(platformJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"defaultAlternateRadiusNm\": 250, \"announcement\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(jdbcTemplate.queryForObject(
                "SELECT default_alternate_radius_nm FROM system_setting WHERE id = 1", Integer.class))
                .isEqualTo(200);
        Integer auditRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'settings.updated'", Integer.class);
        assertThat(auditRows).isZero();
    }
}
