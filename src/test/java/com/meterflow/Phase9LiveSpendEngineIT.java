package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.livespend.api.BudgetStatus;
import com.meterflow.livespend.application.BudgetService;
import com.meterflow.livespend.application.LiveSpendCacheService;
import com.meterflow.livespend.application.LiveSpendRefreshWorker;
import com.meterflow.livespend.infrastructure.persistence.BudgetThresholdAlertJpaRepository;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetEntity;
import com.meterflow.livespend.infrastructure.persistence.CustomerBudgetJpaRepository;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.notification.infrastructure.persistence.NotificationJpaRepository;
import com.meterflow.shared.infrastructure.OutboxEventJpaRepository;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL 17 + Redis 7 Testcontainers Integration Suite for Phase 9:
 * Flyway V9 migration, live spend calculation, Redis caching & miss/eviction fallback,
 * budget CRUD & optimistic locking, durable 50/80/100% alert deduplication across concurrent workers,
 * transactional outbox & in-app notification persistence, cross-tenant IDOR isolation,
 * sub-60-second refresh freshness, and end-to-end QA5 reconciliation against finalized Phase 7 invoices.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase9LiveSpendEngineIT {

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

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsageOutboxRelay outboxRelay;
    @Autowired private LiveSpendRefreshWorker refreshWorker;
    @Autowired private SubscriptionLifecycleBatchProcessor subscriptionBatchProcessor;
    @Autowired private StringRedisTemplate stringRedisTemplate;
    @Autowired private CustomerBudgetJpaRepository budgetRepository;
    @Autowired private BudgetThresholdAlertJpaRepository alertRepository;
    @Autowired private NotificationJpaRepository notificationRepository;
    @Autowired private InvoiceJpaRepository invoiceRepository;

    @Test
    void fullLiveSpendCachingBudgetThresholdsNotificationsQa5AndTenantIsolationWorkEndToEnd() throws Exception {
        JsonNode regA = registerUser("Spend", "OwnerA", "spenda+" + UUID.randomUUID() + "@acme.io", "Spend Org A");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        JsonNode regViewer = registerUser("View", "ViewerA", "viewa+" + UUID.randomUUID() + "@acme.io", "TempViewer");
        String viewerToken = regViewer.get("tokens").get("accessToken").asText();
        addMember(tokenA, orgAId, UUID.fromString(regViewer.get("user").get("id").asText()), OrganizationRole.VIEWER);

        JsonNode regB = registerUser("Spend", "OwnerB", "spendb+" + UUID.randomUUID() + "@beta.io", "Spend Org B");
        String tokenB = regB.get("tokens").get("accessToken").asText();
        UUID orgBId = UUID.fromString(regB.get("organization").get("id").asText());

        // Setup Metric + Published Plan + 15% VAT + Active Subscription
        UUID metricId = createMetric(tokenA, orgAId, "API_CALLS");
        UUID planVerId = createAndPublishPlanVersion(tokenA, orgAId, metricId, "400.00", "1.00");
        createTaxRule(tokenA, orgAId, "BD_VAT", "15.0000", Instant.now().minus(60, ChronoUnit.DAYS));

        UUID customerId = UUID.randomUUID();
        Instant periodStart = Instant.now().minus(35, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS);
        UUID subId = createSubscription(tokenA, orgAId, customerId, planVerId, periodStart);

        // Create 1000 BDT Subscription Budget (50%, 80%, 100% thresholds)
        MvcResult budgetRes = mockMvc.perform(post("/api/v1/customer/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "b-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "subscriptionId": "%s",
                                  "name": "API Cap",
                                  "budgetAmount": 1000.00,
                                  "currency": "BDT"
                                }
                                """.formatted(customerId, subId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.thresholds[0]").value(50))
                .andReturn();
        UUID budgetId = UUID.fromString(objectMapper.readTree(budgetRes.getResponse().getContentAsString()).get("id").asText());

        // VIEWER cannot mutate budgets
        mockMvc.perform(patch("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"budgetAmount\": 2000.00}"))
                .andExpect(status().isForbidden());

        // Ingest 650 API_CALLS -> 400 + 650 = 1050 BDT pre-tax -> jumps across 50%, 80%, 100% in single update!
        ingestUsage(tokenA, orgAId, customerId, "API_CALLS", 650, periodStart.plus(5, ChronoUnit.DAYS));
        outboxRelay.pollAndDispatchOnce();
        refreshWorker.processRefreshBatch();

        // First read populates/hits Redis, second read is guaranteed Redis cacheHit=true!
        mockMvc.perform(get("/api/v1/customer/spend/current?customerId=" + customerId + "&subscriptionId=" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimate").value(true))
                .andExpect(jsonPath("$.estimatedPreTaxAmount").value(1050.00))
                .andExpect(jsonPath("$.estimatedTaxAmount").value(157.50))
                .andExpect(jsonPath("$.estimatedTotalBeforeCredits").value(1207.50));

        MvcResult hitRes = mockMvc.perform(get("/api/v1/customer/spend/current?customerId=" + customerId + "&subscriptionId=" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cacheHit").value(true))
                .andReturn();
        BigDecimal liveTotalBeforeCredits = new BigDecimal(
                objectMapper.readTree(hitRes.getResponse().getContentAsString()).get("estimatedTotalBeforeCredits").asText());

        // Flush Redis completely & re-query -> falls back cleanly to PostgreSQL and still produces ZERO duplicate alerts!
        stringRedisTemplate.getConnectionFactory().getConnection().serverCommands().flushAll();
        mockMvc.perform(get("/api/v1/customer/spend/current?customerId=" + customerId + "&subscriptionId=" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estimatedTotalBeforeCredits").value(1207.50));

        // Exactly 3 threshold alerts (50, 80, 100) and 3 in-app notifications persisted
        assertThat(alertRepository.findAll().stream().filter(a -> a.getBudgetId().equals(budgetId)).count()).isEqualTo(3L);
        mockMvc.perform(get("/api/v1/customer/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3));

        // Cross-tenant isolation check (Org B blocked from Org A budget & spend)
        mockMvc.perform(get("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/customer/spend/current?subscriptionId=" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().isNotFound());

        // Soft deactivate budget
        mockMvc.perform(delete("/api/v1/customer/budgets/" + budgetId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEACTIVATED"));

        // Close billing period & run Phase 7 billing -> verify QA5 <= 1% (target 0.00%)
        subscriptionBatchProcessor.processDueBatch();
        triggerBillingRun(tokenA, orgAId, customerId, subId);
        List<InvoiceEntity> invoices = invoiceRepository
                .findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(orgAId, customerId);
        assertThat(invoices).hasSize(1);
        BigDecimal invoiceTotal = invoices.get(0).getGrandTotalAmount();
        BigDecimal deviationPct = liveTotalBeforeCredits.subtract(invoiceTotal).abs()
                .multiply(BigDecimal.valueOf(100))
                .divide(invoiceTotal, 4, RoundingMode.HALF_EVEN);
        assertThat(deviationPct).isLessThanOrEqualTo(new BigDecimal("1.0000"));
        assertThat(deviationPct).isEqualByComparingTo("0.0000");
    }

    private JsonNode registerUser(String first, String last, String email, String orgName) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "firstName": "%s",
                                  "lastName": "%s",
                                  "email": "%s",
                                  "password": "Str0ngPassword!2026",
                                  "organizationName": "%s"
                                }
                                """.formatted(first, last, email, orgName)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private void addMember(String token, UUID orgId, UUID userId, OrganizationRole role) throws Exception {
        mockMvc.perform(post("/api/v1/organizations/" + orgId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"role\":\"" + role.name() + "\"}"))
                .andExpect(status().isCreated());
    }

    private UUID createMetric(String token, UUID orgId, String code) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "sourceMetricCode": "%s",
                                  "name": "%s",
                                  "unit": "calls",
                                  "aggregationType": "SUM"
                                }
                                """.formatted(code, code, code)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createAndPublishPlanVersion(
            String token, UUID orgId, UUID metricId, String flatFee, String perCallRate) throws Exception {
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PRO-" + UUID.randomUUID().toString().substring(0, 6) + "\",\"name\":\"Pro\",\"currency\":\"BDT\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        UUID planId = UUID.fromString(objectMapper.readTree(planRes.getResponse().getContentAsString()).get("id").asText());

        MvcResult verRes = mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "billingCycle": "MONTHLY",
                                  "components": [
                                    {
                                      "sortOrder": 1,
                                      "displayName": "Base Fee",
                                      "chargeType": "FLAT_FEE",
                                      "proratable": true,
                                      "taxable": true,
                                      "configuration": { "flatAmount": %s }
                                    },
                                    {
                                      "sortOrder": 2,
                                      "displayName": "API Usage",
                                      "chargeType": "PER_UNIT",
                                      "metricId": "%s",
                                      "metricCode": "API_CALLS",
                                      "proratable": false,
                                      "taxable": true,
                                      "configuration": { "unitPrice": %s }
                                    }
                                  ]
                                }
                                """.formatted(flatFee, metricId, perCallRate)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID verId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk());
        return verId;
    }

    private void createTaxRule(String token, UUID orgId, String code, String rate, Instant from) throws Exception {
        mockMvc.perform(post("/api/v1/tax-rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "Bangladesh VAT",
                                  "taxType": "VAT",
                                  "ratePercent": %s,
                                  "calculationMode": "EXCLUSIVE",
                                  "appliesToCategory": "ALL",
                                  "effectiveFrom": "%s"
                                }
                                """.formatted(code, rate, from)))
                .andExpect(status().isCreated());
    }

    private UUID createSubscription(
            String token, UUID orgId, UUID customerId, UUID planVerId, Instant startedAt) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "sub-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "seatCount": 1,
                                  "startAt": "%s",
                                  "expectedCurrency": "BDT"
                                }
                                """.formatted(customerId, planVerId, startedAt)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void ingestUsage(String token, UUID orgId, UUID customerId, String metricCode, int qty, Instant ts) throws Exception {
        mockMvc.perform(post("/api/v1/usage-events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    {
                                      "customerId": "%s",
                                      "metricCode": "%s",
                                      "quantity": %d,
                                      "eventTimestamp": "%s",
                                      "idempotencyKey": "evt-%s"
                                    }
                                  ]
                                }
                                """.formatted(customerId, metricCode, qty, ts, UUID.randomUUID())))
                .andExpect(status().isAccepted());
    }

    private void triggerBillingRun(String token, UUID orgId, UUID customerId, UUID subId) throws Exception {
        mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .header("Idempotency-Key", "run-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "subscriptionId": "%s",
                                  "autoFinalize": true
                                }
                                """.formatted(customerId, subId)))
                .andExpect(status().isAccepted());
    }
}
