package com.aerotally.iam.web;

import com.aerotally.iam.client.TenantPlanStatsClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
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
class IamBillingApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private TenantPlanStatsClient planStatsClient;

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

    @Test
    void planCatalogListsActivePlansWithDemoPrices() throws Exception {
        mockMvc.perform(get("/api/v1/subscription-plans")
                        .with(tenantJwt(2, 1, List.of("subscription:read"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[0].code").value("starter"))
                .andExpect(jsonPath("$.data.items[0].priceCents").value(0))
                .andExpect(jsonPath("$.data.items[?(@.code == 'pro')].priceCents", hasItem(29900)))
                .andExpect(jsonPath("$.data.items[?(@.code == 'enterprise')].calcQuotaMonthly", hasItem(10000)));

        mockMvc.perform(get("/api/v1/subscription-plans")
                        .with(tenantJwt(3, 1, List.of("flightplan:read"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void createOrderRequiresManagePermissionAndValidatesPlan() throws Exception {
        mockMvc.perform(post("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, List.of("subscription:read")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(post("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "subscription:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(org.hamcrest.Matchers.matchesPattern("^ORD-[0-9A-Z-]{10,40}$")))
                .andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.planName").value("专业版"))
                .andExpect(jsonPath("$.data.amountCents").value(29900))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.paymentProvider").value("DEMO"))
                .andExpect(jsonPath("$.data.createdAt").exists());

        mockMvc.perform(post("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "subscription:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(post("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, List.of("subscription:read", "subscription:manage")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"BAD CODE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void payingDemoOrderSwitchesSubscriptionIdempotentlyAndStaysTenantScoped() throws Exception {
        List<String> manage = List.of("subscription:read", "subscription:manage", "flightplan:read");
        jdbcTemplate.update("UPDATE tenant_subscription SET used_calc_count = 12 WHERE tenant_id = 1");

        MvcResult created = mockMvc.perform(post("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, manage))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planCode\":\"pro\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode order = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        String orderNo = order.path("orderNo").asText();

        mockMvc.perform(post("/api/v1/subscription/orders/" + orderNo + "/pay")
                        .with(tenantJwt(2, 2, manage)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(post("/api/v1/subscription/orders/" + orderNo + "/pay")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.paidAt").exists());

        mockMvc.perform(get("/api/v1/subscription").with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.planCode").value("pro"))
                .andExpect(jsonPath("$.data.planName").value("专业版"))
                .andExpect(jsonPath("$.data.calcQuotaMonthly").value(1000))
                .andExpect(jsonPath("$.data.calcUsed").value(12))
                .andExpect(jsonPath("$.data.remaining").value(988))
                .andExpect(jsonPath("$.data.features.apiKeys").value(true))
                .andExpect(jsonPath("$.data.endsAt").exists());

        mockMvc.perform(get("/api/v1/subscription/orders")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value(orderNo))
                .andExpect(jsonPath("$.data.items[0].status").value("PAID"));

        mockMvc.perform(post("/api/v1/subscription/orders/" + orderNo + "/pay")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PAID"));

        Integer auditRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action IN ('subscription.order.created','subscription.order.paid')",
                Integer.class);
        assertThat(auditRows).isEqualTo(2);
        Integer paidRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM subscription_order WHERE order_no = ? AND tenant_id = 1 AND status = 'PAID'",
                Integer.class, orderNo);
        assertThat(paidRows).isEqualTo(1);

        mockMvc.perform(post("/api/v1/subscription/orders/ORD-20260101000000-ABCDEF/pay")
                        .with(tenantJwt(2, 1, manage)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
