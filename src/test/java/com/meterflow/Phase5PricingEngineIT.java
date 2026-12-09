package com.meterflow;

import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionEntity;
import com.meterflow.catalogue.infrastructure.persistence.PricingPlanVersionJpaRepository;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.application.UsageOutboxRelay;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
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
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL + Redis Testcontainers IT verifying Phase 5 Flyway V5 schema,
 * plan versioning immutability, multi-strategy charge persistence, Phase 4 aggregation integration,
 * calculation traceability, optimistic locking, and cross-tenant isolation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase5PricingEngineIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void registerRedisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UsageOutboxRelay outboxRelay;

    @Autowired
    private PricingPlanVersionJpaRepository versionJpaRepository;

    @Test
    void fullPricingLifecycleCalculationsImmutabilityAndTenantIsolationWorkEndToEnd() throws Exception {
        JsonNode regA = registerUser("Price", "OwnerA", "pricea+" + UUID.randomUUID() + "@acme.io", "Pricing Org A");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        JsonNode regB = registerUser("Price", "OwnerB", "priceb+" + UUID.randomUUID() + "@beta.io", "Pricing Org B");
        String tokenB = regB.get("tokens").get("accessToken").asText();

        String devEmail = "pricedev+" + UUID.randomUUID() + "@acme.io";
        String devToken = registerUser("Dev", "User", devEmail, "Temp Dev Org")
                .get("tokens").get("accessToken").asText();
        addMember(tokenA, orgAId, devEmail, OrganizationRole.DEVELOPER);

        // 1. Create Phase 3 metrics & ingest Phase 4 usage events
        UUID customerId = UUID.randomUUID();
        String apiMetricId = createMetric(tokenA, "API_CALLS", "SUM", null);
        String seatMetricId = createMetric(tokenA, "ACTIVE_SEATS", "LATEST_VALUE", null);

        Instant dayStart = Instant.now().truncatedTo(ChronoUnit.DAYS);
        Instant dayEnd = dayStart.plus(1, ChronoUnit.DAYS);
        Instant eventTs = dayStart.plusSeconds(300);

        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    { "customerId": "%s", "metricCode": "API_CALLS", "quantity": 1500, "timestamp": "%s", "idempotencyKey": "p5-api-1" },
                                    { "customerId": "%s", "metricCode": "ACTIVE_SEATS", "quantity": 4, "timestamp": "%s", "idempotencyKey": "p5-seat-1" }
                                  ]
                                }
                                """.formatted(customerId, eventTs, customerId, eventTs)))
                .andExpect(status().isAccepted());

        assertThat(outboxRelay.pollAndDispatchOnce()).isGreaterThan(0);

        // 2. Create pricing plan (BDT) + DRAFT version
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "PRO_SAAS_BDT",
                                  "name": "Pro SaaS BDT",
                                  "description": "Flat + Free allowance graduated API + seats",
                                  "currency": "BDT"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        String planId = objectMapper.readTree(planRes.getResponse().getContentAsString()).get("id").asText();

        String versionBody = """
                {
                  "billingCycle": "MONTHLY",
                  "planMinimumCommitment": { "minimumAmount": 2000.00 },
                  "components": [
                    {
                      "sortOrder": 1,
                      "displayName": "Platform Fee",
                      "chargeType": "FLAT_FEE",
                      "configuration": { "flatAmount": 500.00 }
                    },
                    {
                      "sortOrder": 2,
                      "displayName": "API Usage",
                      "chargeType": "GRADUATED_TIER",
                      "metricId": "%s",
                      "configuration": {},
                      "freeAllowance": { "allowanceQuantity": 1000, "windowGranularity": "DAILY" },
                      "tiers": [
                        { "tierIndex": 1, "lowerBound": 0, "upperBound": 400, "unitPrice": 0.50 },
                        { "tierIndex": 2, "lowerBound": 400, "upperBound": null, "unitPrice": 0.30 }
                      ]
                    },
                    {
                      "sortOrder": 3,
                      "displayName": "Active Seats",
                      "chargeType": "PER_SEAT",
                      "metricId": "%s",
                      "configuration": { "seatPrice": 250.00, "integerSeatsOnly": true }
                    }
                  ]
                }
                """.formatted(apiMetricId, seatMetricId);

        MvcResult verRes = mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(versionBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn();
        UUID versionId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        // Validate + Publish
        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + versionId + "/validate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + versionId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        // Immutability check: PUT on PUBLISHED version returns 409 PLAN_VERSION_IMMUTABLE
        mockMvc.perform(put("/api/v1/pricing-plans/" + planId + "/versions/" + versionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(versionBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("PLAN_VERSION_IMMUTABLE"));

        // 3. Calculate & verify persisted trace breakdown:
        //    Platform: 500.00
        //    API: 1500 - 1000 free = 500 billable -> (400*0.50 + 100*0.30) = 230.00
        //    Seats: 4 * 250.00 = 1000.00
        //    Subtotal = 1730.00 < Plan Minimum 2000.00 -> topUp = 270.00 -> Final = 2000.00 BDT
        MvcResult calcRes = mockMvc.perform(post("/api/v1/pricing/calculations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "%s",
                                  "windowEnd": "%s"
                                }
                                """.formatted(customerId, versionId, dayStart, dayEnd)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subtotalBeforeCommitment").value(1730.0))
                .andExpect(jsonPath("$.commitmentTopUpAmount").value(270.0))
                .andExpect(jsonPath("$.finalTotalAmount").value(2000.0))
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[1].tierAllocations.length()").value(2))
                .andReturn();

        String calcId = objectMapper.readTree(calcRes.getResponse().getContentAsString()).get("calculationId").asText();

        mockMvc.perform(get("/api/v1/pricing/calculations/" + calcId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.finalTotalAmount").value(2000.0));

        // 4. Tenant isolation & RBAC checks
        mockMvc.perform(get("/api/v1/pricing/calculations/" + calcId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "DEV_BLOCKED", "name": "Blocked", "currency": "BDT" }
                                """))
                .andExpect(status().isForbidden());

        // 5. Optimistic locking check on stale version entity
        PricingPlanVersionEntity vCopy1 = versionJpaRepository.findById(versionId).orElseThrow();
        PricingPlanVersionEntity vCopy2 = versionJpaRepository.findById(versionId).orElseThrow();
        vCopy1.markArchived(Instant.now());
        versionJpaRepository.saveAndFlush(vCopy1);
        vCopy2.markArchived(Instant.now());
        assertThatThrownBy(() -> versionJpaRepository.saveAndFlush(vCopy2))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    private JsonNode registerUser(String first, String last, String email, String orgName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "%s",
                                  "lastName": "%s",
                                  "email": "%s",
                                  "password": "Strong-Member-Password-2026!",
                                  "organizationName": "%s"
                                }
                                """.formatted(first, last, email, orgName)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private String createMetric(String token, String code, String aggType, String prop) throws Exception {
        String propPart = prop == null ? "null" : "\"" + prop + "\"";
        MvcResult res = mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "%s", "name": "%s", "unit": "u", "aggregationType": "%s", "eventProperty": %s }
                                """.formatted(code, code, aggType, propPart)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private void addMember(String ownerToken, UUID orgId, String email, OrganizationRole role) throws Exception {
        mockMvc.perform(post("/api/v1/organizations/" + orgId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "%s", "role": "%s" }
                                """.formatted(email, role.name())))
                .andExpect(status().isCreated());
    }
}
