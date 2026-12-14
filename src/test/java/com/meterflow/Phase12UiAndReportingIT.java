package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL 17 + Redis 7 Testcontainers Integration Suite for Phase 12:
 * verifies Thymeleaf SSR + dual-channel HttpSession/CSRF auth, real PostgreSQL
 * ReportingJdbcRepository queries against Flyway V1-V12, RBAC separation between
 * OWNER/BILLING_ADMIN and VIEWER, and full UI-to-API lifecycle integration.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase12UiAndReportingIT {

    @TestConfiguration
    static class MutableClockConfig {
        static final AtomicReference<Instant> NOW =
                new AtomicReference<>(Instant.parse("2026-08-01T00:00:00Z"));

        @Bean
        @Primary
        com.meterflow.shared.api.ClockProvider testClockProvider() {
            return NOW::get;
        }
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void resetClock() {
        MutableClockConfig.NOW.set(Instant.parse("2026-08-01T00:00:00Z"));
    }

    @Test
    void fullEndToEndBrowserSessionReportingQueriesAndRbacIsolationAgainstPostgres() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String ownerEmail = "ui-owner-" + suffix + "@acme.io";
        String viewerEmail = "ui-viewer-" + suffix + "@acme.io";
        UUID customerId = UUID.randomUUID();

        // 1. Browser POST /register creates org + session + redirects to /admin
        MvcResult regResult = mockMvc.perform(post("/register")
                        .with(csrf())
                        .param("firstName", "Phase12")
                        .param("lastName", "Owner")
                        .param("email", ownerEmail)
                        .param("password", "StrongPassword123!")
                        .param("organizationName", "Phase12 UI Org " + suffix))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin"))
                .andReturn();

        MockHttpSession ownerSession = (MockHttpSession) regResult.getRequest().getSession(false);

        // Fetch org ID using session-authenticated REST call
        MvcResult orgsRes = mockMvc.perform(get("/api/v1/organizations").session(ownerSession))
                .andExpect(status().isOk())
                .andReturn();
        String orgId = objectMapper.readTree(orgsRes.getResponse().getContentAsString())
                .get("content").get(0).get("id").asText();

        // 2. Session-authenticated POST without CSRF must be denied (403 ACCESS_DENIED); with CSRF succeeds cleanly
        mockMvc.perform(post("/api/v1/metrics")
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"UI_API_CALLS\",\"name\":\"API Calls\",\"unit\":\"requests\",\"aggregationType\":\"COUNT\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

        mockMvc.perform(post("/api/v1/metrics")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"UI_API_CALLS\",\"name\":\"API Calls\",\"unit\":\"requests\",\"aggregationType\":\"COUNT\"}"))
                .andExpect(status().isCreated());

        // 3. Create USD Pricing Plan + Version + Publish
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"UI_PRO_" + suffix + "\",\"name\":\"UI Pro Plan\",\"currency\":\"USD\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String planId = objectMapper.readTree(planRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult verRes = mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "billingCycle": "MONTHLY",
                                  "components": [
                                    {
                                      "sortOrder": 1,
                                      "displayName": "Platform Fee",
                                      "chargeType": "FLAT_FEE",
                                      "proratable": true,
                                      "taxable": true,
                                      "configuration": { "flatAmount": 25.00 }
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String versionId = objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + versionId + "/publish")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());

        // 4. Provision Subscription + Budget via CSRF-protected session
        mockMvc.perform(post("/api/v1/subscriptions")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\",\"pricingPlanVersionId\":\"" + versionId + "\",\"seatCount\":1}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/customer/budgets")
                        .with(csrf())
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\",\"name\":\"Guardrail\",\"budgetAmount\":100.00,\"currency\":\"USD\",\"thresholds\":[50,80,100]}"))
                .andExpect(status().isCreated());

        // 5. Execute real PostgreSQL Reporting queries via ReportingController
        mockMvc.perform(get("/api/v1/reporting/admin-overview")
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCustomers").value(1))
                .andExpect(jsonPath("$.activeSubscriptions").value(1));

        mockMvc.perform(get("/api/v1/reporting/customers")
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.content[0].activeSubscriptionCount").value(1));

        mockMvc.perform(get("/api/v1/reporting/customers/" + customerId)
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.liveSpendEstimate.estimate").value(true));

        mockMvc.perform(get("/api/v1/reporting/customer-overview")
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()));

        mockMvc.perform(get("/api/v1/reporting/usage-series")
                        .session(ownerSession)
                        .header("X-Organization-Id", orgId))
                .andExpect(status().isOk());

        // 6. Register separate VIEWER user + add as VIEWER member -> verify /admin blocked & /portal allowed
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"V\",\"lastName\":\"User\",\"email\":\"" + viewerEmail + "\",\"password\":\"StrongPassword123!\",\"organizationName\":\"Viewer Temp " + suffix + "\"}"))
                .andExpect(status().isCreated());

        // Add viewerEmail to orgId as VIEWER
        mockMvc.perform(post("/api/v1/organizations/" + orgId + "/members")
                        .with(csrf())
                        .session(ownerSession)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + viewerEmail + "\",\"role\":\"" + OrganizationRole.VIEWER.name() + "\"}"))
                .andExpect(status().isCreated());

        // Login as VIEWER via /login and switch session active org to orgId
        MvcResult viewerLogin = mockMvc.perform(post("/login")
                        .with(csrf())
                        .param("email", viewerEmail)
                        .param("password", "StrongPassword123!"))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        MockHttpSession viewerSession = (MockHttpSession) viewerLogin.getRequest().getSession(false);

        mockMvc.perform(post("/ui/context/organization")
                        .with(csrf())
                        .session(viewerSession)
                        .param("organizationId", orgId)
                        .param("customerId", customerId.toString())
                        .param("returnTo", "/portal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/portal"));

        mockMvc.perform(get("/admin").session(viewerSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/forbidden"));

        mockMvc.perform(get("/api/v1/reporting/admin-overview")
                        .session(viewerSession)
                        .header("X-Organization-Id", orgId))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/portal/spend").session(viewerSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Estimated Usage Charges Only")))
                .andExpect(content().string(not(containsString("Recalculate Live Estimate"))));
    }
}
