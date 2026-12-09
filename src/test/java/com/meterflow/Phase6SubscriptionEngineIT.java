package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.application.LateArrivalClassifier;
import com.meterflow.subscription.api.SubscriptionStatus;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionPeriodJpaRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL + Redis Testcontainers IT verifying Phase 6 Flyway V6 schema,
 * ACID idempotency, trial conversion/expiration, immediate proration & EOP plan changes,
 * pause/resume, cancellations, optimistic locking, tenant isolation, and Phase 3 late-event integration.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase6SubscriptionEngineIT {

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
    private SubscriptionLifecycleBatchProcessor batchProcessor;

    @Autowired
    private SubscriptionJpaRepository subscriptionRepository;

    @Autowired
    private SubscriptionPeriodJpaRepository periodRepository;

    @Autowired
    private LateArrivalClassifier lateArrivalClassifier;

    @Test
    void fullSubscriptionLifecycleIdempotencyTrialsProrationSchedulingAndTenantSafetyWorkEndToEnd() throws Exception {
        JsonNode regA = registerUser("Sub", "OwnerA", "suba+" + UUID.randomUUID() + "@acme.io", "Sub Org A");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        JsonNode regB = registerUser("Sub", "OwnerB", "subb+" + UUID.randomUUID() + "@beta.io", "Sub Org B");
        String tokenB = regB.get("tokens").get("accessToken").asText();

        String devEmail = "subdev+" + UUID.randomUUID() + "@acme.io";
        String devToken = registerUser("Dev", "User", devEmail, "Temp Dev Org")
                .get("tokens").get("accessToken").asText();
        addMember(tokenA, orgAId, devEmail, OrganizationRole.DEVELOPER);

        String seatMetricId = createMetric(tokenA, "ACTIVE_SEATS", "LATEST_VALUE");
        String starterVerId = createAndPublishPlan(tokenA, "STARTER_BDT", "500.00", "100.00", seatMetricId);
        String proVerId = createAndPublishPlan(tokenA, "PRO_BDT", "1500.00", "250.00", seatMetricId);

        // 1. Register default trial config for STARTER_BDT & provision ACTIVE with Idempotency-Key
        mockMvc.perform(put("/api/v1/subscriptions/trial-configurations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "pricingPlanVersionId": "%s",
                                  "trialDays": 14,
                                  "autoConvertToPaid": true,
                                  "usageIncludedDuringTrial": true
                                }
                                """.formatted(starterVerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trialDays").value(14));

        UUID customerId = UUID.randomUUID();
        Instant pastPeriodStart = Instant.now().minus(15, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

        String createBody = """
                {
                  "customerId": "%s",
                  "pricingPlanVersionId": "%s",
                  "seatCount": 2,
                  "startAt": "%s",
                  "expectedCurrency": "BDT"
                }
                """.formatted(customerId, starterVerId, pastPeriodStart);

        MvcResult createRes1 = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p6-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        UUID subId = UUID.fromString(objectMapper.readTree(createRes1.getResponse().getContentAsString()).get("id").asText());

        // Exact Idempotency-Key replay returns identical subscription ID without duplicate insert
        MvcResult createRes2 = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p6-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn();
        assertThat(objectMapper.readTree(createRes2.getResponse().getContentAsString()).get("id").asText())
                .isEqualTo(subId.toString());

        // Same Idempotency-Key with altered payload triggers 409 IDEMPOTENCY_CONFLICT
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p6-create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "seatCount": 3
                                }
                                """.formatted(customerId, starterVerId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_CONFLICT"));

        // 2. Immediate mid-cycle upgrade + proration persistence check
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/changes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p6-up-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetPlanVersionId": "%s",
                                  "timing": "IMMEDIATE",
                                  "targetSeatCount": 3,
                                  "reason": "Mid-cycle upgrade"
                                }
                                """.formatted(proVerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED"))
                .andExpect(jsonPath("$.changeType").value("PLAN_UPGRADE"))
                .andExpect(jsonPath("$.prorationAdjustment.netAdjustmentAmount").isNumber());

        mockMvc.perform(get("/api/v1/subscriptions/" + subId + "/prorations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1));

        // 3. Scheduled EOP downgrade & cancel scheduled change
        MvcResult eopRes = mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/changes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetPlanVersionId": "%s",
                                  "timing": "END_OF_PERIOD",
                                  "targetSeatCount": 1
                                }
                                """.formatted(starterVerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        String eopChangeId = objectMapper.readTree(eopRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(delete("/api/v1/subscriptions/" + subId + "/changes/" + eopChangeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // 4. Pause & Resume
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/pause")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "reason": "Temporary hold" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAUSED"))
                .andExpect(jsonPath("$.usageEligible").value(false));

        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/resume")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.usageEligible").value(true));

        // 5. Trial auto-conversion & expiration via real Postgres batch processor
        UUID trialCustomerId = UUID.randomUUID();
        Instant pastTrialStart = Instant.now().minus(20, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        MvcResult trialRes = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "startAt": "%s",
                                  "startTrial": true
                                }
                                """.formatted(trialCustomerId, starterVerId, pastTrialStart)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andReturn();
        UUID trialSubId = UUID.fromString(objectMapper.readTree(trialRes.getResponse().getContentAsString()).get("id").asText());

        UUID expireCustomerId = UUID.randomUUID();
        MvcResult expireTrialRes = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "startAt": "%s",
                                  "startTrial": true,
                                  "trialConfig": {
                                    "trialDays": 7,
                                    "autoConvertToPaid": false,
                                    "usageIncludedDuringTrial": false
                                  }
                                }
                                """.formatted(expireCustomerId, starterVerId, pastTrialStart)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("TRIALING"))
                .andReturn();
        UUID expireTrialSubId = UUID.fromString(objectMapper.readTree(expireTrialRes.getResponse().getContentAsString()).get("id").asText());

        var batchResult = batchProcessor.processDueBatch();
        assertThat(batchResult.trialsConverted()).isGreaterThanOrEqualTo(1);
        assertThat(batchResult.trialsExpired()).isGreaterThanOrEqualTo(1);
        assertThat(subscriptionRepository.findById(trialSubId).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscriptionRepository.findById(expireTrialSubId).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.EXPIRED);

        // 6. Immediate cancellation closes period -> feeds Phase 3 LateArrivalClassifier!
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "timing": "IMMEDIATE", "reason": "Customer requested termination" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.usageEligible").value(false));

        // Terminal transition guard + failure history persistence
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/pause")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("INVALID_STATE_TRANSITION"));

        SubscriptionPeriodEntity closedPeriod = periodRepository
                .findBySubscriptionIdOrderByPeriodIndexDesc(subId).stream()
                .filter(p -> p.getClosedAt() != null)
                .findFirst().orElseThrow();
        Instant inPeriodEvent = closedPeriod.getPeriodStart().plusSeconds(60);
        Instant withinGraceIngest = closedPeriod.getClosedAt().plus(2, ChronoUnit.HOURS);
        Instant beyondGraceIngest = closedPeriod.getClosedAt().plus(73, ChronoUnit.HOURS);

        assertThat(lateArrivalClassifier.classify(orgAId, customerId, inPeriodEvent, withinGraceIngest).lateArrivalStatus())
                .isEqualTo(LateArrivalStatus.LATE_WITHIN_GRACE);
        assertThat(lateArrivalClassifier.classify(orgAId, customerId, inPeriodEvent, beyondGraceIngest).lateArrivalStatus())
                .isEqualTo(LateArrivalStatus.BEYOND_GRACE_WINDOW);

        // 7. Tenant isolation & RBAC checks
        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SUBSCRIPTION_NOT_FOUND"));

        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden());

        // 8. @Version optimistic locking guard
        SubscriptionEntity sCopy1 = subscriptionRepository.findById(trialSubId).orElseThrow();
        SubscriptionEntity sCopy2 = subscriptionRepository.findById(trialSubId).orElseThrow();
        sCopy1.pause("Lock 1", Instant.now());
        subscriptionRepository.saveAndFlush(sCopy1);
        sCopy2.pause("Stale lock 2", Instant.now());
        assertThatThrownBy(() -> subscriptionRepository.saveAndFlush(sCopy2))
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

    private String createMetric(String token, String code, String aggType) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "%s", "name": "%s", "unit": "u", "aggregationType": "%s" }
                                """.formatted(code, code, aggType)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText();
    }

    private String createAndPublishPlan(
            String token, String code, String flatAmount, String seatPrice, String seatMetricId
    ) throws Exception {
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "%s", "name": "%s", "currency": "BDT" }
                                """.formatted(code, code)))
                .andExpect(status().isCreated())
                .andReturn();
        String planId = objectMapper.readTree(planRes.getResponse().getContentAsString()).get("id").asText();

        MvcResult verRes = mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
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
                                      "configuration": { "flatAmount": %s }
                                    },
                                    {
                                      "sortOrder": 2,
                                      "displayName": "Seats",
                                      "chargeType": "PER_SEAT",
                                      "metricId": "%s",
                                      "proratable": true,
                                      "configuration": { "seatPrice": %s, "integerSeatsOnly": true }
                                    }
                                  ]
                                }
                                """.formatted(flatAmount, seatMetricId, seatPrice)))
                .andExpect(status().isCreated())
                .andReturn();
        String verId = objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        return verId;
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
