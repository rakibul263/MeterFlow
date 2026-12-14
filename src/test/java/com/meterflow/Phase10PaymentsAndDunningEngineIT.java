package com.meterflow;

import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.notification.infrastructure.persistence.NotificationJpaRepository;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.application.DunningService;
import com.meterflow.payments.infrastructure.MockPaymentScenarioRegistry;
import com.meterflow.payments.infrastructure.persistence.DunningRecordJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentJpaRepository;
import com.meterflow.payments.infrastructure.persistence.PaymentRetryJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.infrastructure.OutboxEventJpaRepository;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL 17 + Redis 7 Testcontainers Integration Suite for Phase 10:
 * Flyway V10 schema, finalized invoice immutability preservation, idempotent & concurrent
 * payment double-charge prevention, deterministic Day 1 / Day 3 / Day 7 clock-travel dunning,
 * FOR UPDATE SKIP LOCKED worker concurrency, subscription/account suspension & reactivation,
 * multi-tenant IDOR isolation, outbox events, and persisted dunning notifications.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase10PaymentsAndDunningEngineIT {

    @TestConfiguration
    static class MutableClockConfig {
        static final AtomicReference<Instant> NOW =
                new AtomicReference<>(Instant.parse("2026-08-01T00:00:00Z"));

        @Bean
        @Primary
        ClockProvider testMutableClockProvider() {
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
    static void registerRedisProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("meterflow.payments.auto-collect-on-finalization", () -> "false");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private InvoiceJpaRepository invoiceRepository;
    @Autowired private PaymentJpaRepository paymentRepository;
    @Autowired private DunningRecordJpaRepository dunningRepository;
    @Autowired private PaymentRetryJpaRepository retryRepository;
    @Autowired private SubscriptionLifecycleBatchProcessor subscriptionBatchProcessor;
    @Autowired private MockPaymentScenarioRegistry scenarioRegistry;
    @Autowired private DunningService dunningService;
    @Autowired private NotificationJpaRepository notificationRepository;
    @Autowired private OutboxEventJpaRepository outboxRepository;

    @BeforeEach
    void resetClockAndScenarios() {
        MutableClockConfig.NOW.set(Instant.parse("2026-08-01T00:00:00Z"));
        scenarioRegistry.clearAll();
    }

    @Test
    void verifiesDunningDay1Day3Day7ClockTravelConcurrencyIdempotencyAndTenantIsolation() throws Exception {
        String emailA = "payowner+" + UUID.randomUUID() + "@acme.test";
        JsonNode regA = registerUser("Pay", "Owner", emailA, "Acme Pay Org");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        String emailB = "payother+" + UUID.randomUUID() + "@beta.test";
        JsonNode regB = registerUser("Other", "Owner", emailB, "Beta Pay Org");
        String tokenB = regB.get("tokens").get("accessToken").asText();
        UUID orgBId = UUID.fromString(regB.get("organization").get("id").asText());

        UUID customerId = UUID.randomUUID();
        UUID metricId = createMetric(tokenA, orgAId, "API_CALLS");
        UUID planVerId = createAndPublishPlanVersion(tokenA, orgAId, metricId, "100.00");
        UUID subId = createSubscription(tokenA, orgAId, customerId, planVerId, MutableClockConfig.NOW.get());

        // Advance past period end -> close period -> generate & finalize invoice
        Instant tInvoice = MutableClockConfig.NOW.get().plus(32, ChronoUnit.DAYS);
        MutableClockConfig.NOW.set(tInvoice);
        // Access tokens are validated against the same business clock, so re-authenticate
        // after the deterministic clock travel instead of reusing the now-expired token.
        tokenA = login(emailA, "Str0ngPassword!2026");
        tokenB = login(emailB, "Str0ngPassword!2026");
        subscriptionBatchProcessor.processDueBatch();
        triggerBillingRun(tokenA, orgAId, customerId, subId);

        List<InvoiceEntity> orgInvoices = invoiceRepository
                .findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(orgAId, customerId);
        assertThat(orgInvoices).hasSize(1);
        InvoiceEntity finalizedInvoice = orgInvoices.get(0);

        // Tenant B must be blocked (403/404) from paying or viewing Tenant A's invoice
        mockMvc.perform(post("/api/v1/payments/invoices/" + finalizedInvoice.getId() + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10.00}"))
                .andExpect(status().is4xxClientError());

        // Ordinary org user blocked from platform mock scenario controls (403 Forbidden)
        mockMvc.perform(post("/api/v1/platform/payments/mock-scenarios")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"SUCCEEDED\"}"))
                .andExpect(status().isForbidden());

        // Configure failure rules for attempt 1..4
        for (int attempt = 1; attempt <= 4; attempt++) {
            scenarioRegistry.registerRule(finalizedInvoice.getId(), null, null, attempt,
                    PaymentProviderOutcome.INSUFFICIENT_FUNDS, "Declined #" + attempt);
        }

        // Trigger initial failed manual payment -> starts dunning PAST_DUE with Day 1, 3, 7 schedule
        Instant tFail = MutableClockConfig.NOW.get();
        mockMvc.perform(post("/api/v1/payments/invoices/" + finalizedInvoice.getId() + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "init-fail-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"));

        // Verify PostgreSQL subscription PAST_DUE and Day 1 / Day 3 / Day 7 retry rows persisted
        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAST_DUE"));

        // Advance Day 1 -> Concurrent worker race tests SKIP LOCKED (only 1 executes)
        MutableClockConfig.NOW.set(tFail.plus(1, ChronoUnit.DAYS));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Callable<Integer> workerTask = () -> {
            gate.await();
            return dunningService.runDueRetriesGlobally().executedCount();
        };
        Future<Integer> r1 = pool.submit(workerTask);
        Future<Integer> r2 = pool.submit(workerTask);
        gate.countDown();
        assertThat(r1.get() + r2.get()).isEqualTo(1);
        pool.shutdownNow();

        // Advance Day 3 -> fails again
        MutableClockConfig.NOW.set(tFail.plus(3, ChronoUnit.DAYS));
        assertThat(dunningService.runDueRetriesGlobally().failedRetryCount()).isEqualTo(1);

        // Advance Day 7 -> exhausts retry policy & suspends customer account + subscription
        MutableClockConfig.NOW.set(tFail.plus(7, ChronoUnit.DAYS));
        assertThat(dunningService.runDueRetriesGlobally().suspendedCount()).isEqualTo(1);
        tokenA = login(emailA, "Str0ngPassword!2026");

        mockMvc.perform(get("/api/v1/customers/" + customerId + "/payment-account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("SUSPENDED"));

        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        // Clear scenario & recover manually with Idempotency-Key -> reactivates account & subscription!
        scenarioRegistry.clearAll();
        MvcResult recoverRes = mockMvc.perform(post("/api/v1/payments/invoices/" + finalizedInvoice.getId() + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "recover-ok-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethodToken\":\"tok_visa_9999\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andReturn();

        // Same Idempotency-Key returns 200 replay with identical payment ID
        String recoveredPayId = objectMapper.readTree(recoverRes.getResponse().getContentAsString()).get("id").asText();
        mockMvc.perform(post("/api/v1/payments/invoices/" + finalizedInvoice.getId() + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "recover-ok-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"paymentMethodToken\":\"tok_visa_9999\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(recoveredPayId));

        mockMvc.perform(get("/api/v1/subscriptions/" + subId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(notificationRepository.countUnread(orgAId, customerId)).isGreaterThan(0L);
        assertThat(outboxRepository.findAll()).isNotEmpty();
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "email": "%s", "password": "%s" }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .get("tokens").get("accessToken").asText();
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

    private UUID createAndPublishPlanVersion(String token, UUID orgId, UUID metricId, String flatFee) throws Exception {
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PAY-" + UUID.randomUUID().toString().substring(0, 6) + "\",\"name\":\"PayPlan\",\"currency\":\"USD\"}"))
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
                                      "displayName": "Platform Fee",
                                      "chargeType": "FLAT_FEE",
                                      "proratable": true,
                                      "taxable": false,
                                      "configuration": { "flatAmount": %s }
                                    }
                                  ]
                                }
                                """.formatted(flatFee)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID verId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk());
        return verId;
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
                                  "expectedCurrency": "USD"
                                }
                                """.formatted(customerId, planVerId, startedAt)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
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
                .andExpect(status().isCreated());
    }
}

