package com.meterflow;

import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceLineJpaRepository;
import com.meterflow.livespend.application.LiveSpendRefreshWorker;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.payments.api.PaymentProviderOutcome;
import com.meterflow.payments.infrastructure.MockPaymentScenarioRegistry;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import com.meterflow.webhook.application.WebhookDeliveryService;
import com.meterflow.webhook.domain.WebhookHmacSigner;
import com.meterflow.webhook.infrastructure.persistence.WebhookEndpointSecretJpaRepository;
import com.meterflow.webhook.infrastructure.persistence.WebhookReplayRecordJpaRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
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

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL 17 + Redis 7 + local embedded HttpServer Testcontainers Integration Suite for Phase 11:
 * Flyway V11 tables/constraints, AES-256-GCM secret storage, invoice.finalised / payment.failed /
 * usage.threshold_reached ingestion, signed HTTP delivery, backoff retry, secret rotation & manual replay,
 * multi-tenant IDOR isolation, read-only historical pricing plan simulation & child rerun, and finalized invoice immutability.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase11WebhooksAndSimulationEngineIT {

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
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        registry.add("meterflow.webhook.security.require-https", () -> "false");
        registry.add("meterflow.webhook.security.allow-private-targets", () -> "true");
        registry.add("meterflow.webhook.delivery.scheduler-enabled", () -> "false");
        registry.add("meterflow.payments.auto-collect-on-finalization", () -> "false");
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UsageOutboxRelay outboxRelay;
    @Autowired private LiveSpendRefreshWorker refreshWorker;
    @Autowired private SubscriptionLifecycleBatchProcessor subscriptionBatchProcessor;
    @Autowired private MockPaymentScenarioRegistry scenarioRegistry;
    @Autowired private WebhookDeliveryService webhookDeliveryService;
    @Autowired private WebhookHmacSigner hmacSigner;
    @Autowired private WebhookEndpointSecretJpaRepository secretRepository;
    @Autowired private WebhookReplayRecordJpaRepository replayRepository;
    @Autowired private InvoiceJpaRepository invoiceRepository;
    @Autowired private InvoiceLineJpaRepository invoiceLineRepository;
    @Autowired private SubscriptionJpaRepository subscriptionRepository;

    private HttpServer receiverServer;

    @BeforeEach
    void resetState() {
        MutableClockConfig.NOW.set(Instant.parse("2026-08-01T00:00:00Z"));
        scenarioRegistry.clearAll();
    }

    @AfterEach
    void stopReceiverServer() {
        if (receiverServer != null) {
            receiverServer.stop(0);
        }
    }

    @Test
    void endToEndWebhooksRetryReplayRotationAndHistoricalPricingSimulationPreserveImmutability() throws Exception {
        List<CapturedWebhook> received = new CopyOnWriteArrayList<>();
        AtomicInteger responseStatus = new AtomicInteger(200);
        receiverServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiverServer.createContext("/hooks", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            received.add(new CapturedWebhook(
                    new String(body, StandardCharsets.UTF_8),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Id"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Event-Type"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Timestamp"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Signature"),
                    exchange.getRequestHeaders().getFirst("X-MeterFlow-Delivery-Id")
            ));
            int code = responseStatus.get();
            exchange.sendResponseHeaders(code, -1);
            exchange.close();
        });
        receiverServer.start();
        String endpointUrl = "http://127.0.0.1:" + receiverServer.getAddress().getPort() + "/hooks";

        String emailA = "p11a+" + UUID.randomUUID() + "@acme.test";
        JsonNode regA = registerUser("Phase11", "OwnerA", emailA, "Acme P11 Org");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        String emailB = "p11b+" + UUID.randomUUID() + "@beta.test";
        JsonNode regB = registerUser("Phase11", "OwnerB", emailB, "Beta P11 Org");
        String tokenB = regB.get("tokens").get("accessToken").asText();
        UUID orgBId = UUID.fromString(regB.get("organization").get("id").asText());

        // 1. Register webhook endpoint & verify secret encryption and zero leakage on GET
        MvcResult epRes = mockMvc.perform(post("/api/v1/customer/webhook-endpoints")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "url": "%s",
                                  "description": "Production Billing Listener",
                                  "subscribedEvents": ["invoice.finalised", "payment.failed", "usage.threshold_reached"]
                                }
                                """.formatted(endpointUrl)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.secretVersion").value(1))
                .andReturn();
        JsonNode epJson = objectMapper.readTree(epRes.getResponse().getContentAsString());
        UUID endpointId = UUID.fromString(epJson.get("endpoint").get("id").asText());
        String v1Secret = epJson.get("signingSecret").asText();
        assertThat(v1Secret).startsWith("whsec_");

        var storedSecrets = secretRepository.findByWebhookEndpointIdOrderBySecretVersionDesc(endpointId);
        assertThat(storedSecrets).hasSize(1);
        assertThat(storedSecrets.get(0).getEncryptedSecret()).startsWith("v1:").doesNotContain(v1Secret);

        mockMvc.perform(get("/api/v1/customer/webhook-endpoints/" + endpointId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(v1Secret))));

        // Cross-tenant access rejected
        mockMvc.perform(get("/api/v1/customer/webhook-endpoints/" + endpointId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().is4xxClientError());

        // 2. Setup metric, Starter Plan, Alternative Growth Plan, VAT tax rule, Subscription, Budget
        UUID customerId = UUID.randomUUID();
        UUID metricId = createMetric(tokenA, orgAId, "API_CALLS");
        UUID starterPlanVerId = createAndPublishFlatPlusPerUnitPlan(tokenA, orgAId, metricId, "400.00", "1.00");
        UUID growthPlanVerId = createAndPublishGraduatedGrowthPlan(tokenA, orgAId, metricId, "600.00");
        createVatRule(tokenA, orgAId, "BD_VAT", "15.0000", Instant.parse("2026-01-01T00:00:00Z"));

        Instant startTs = MutableClockConfig.NOW.get();
        UUID subId = createSubscription(tokenA, orgAId, customerId, starterPlanVerId, startTs);

        mockMvc.perform(post("/api/v1/customer/budgets")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "budget-" + UUID.randomUUID())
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
                .andExpect(status().isCreated());

        // Ingest 650 calls on day 5 -> 400 + 650 = 1050 BDT -> triggers usage.threshold_reached webhook event!
        // Move the business clock to the event time (and re-authenticate) so the event is not rejected
        // as being in the future relative to the frozen clock.
        MutableClockConfig.NOW.set(startTs.plus(5, ChronoUnit.DAYS));
        tokenA = login(emailA, "Str0ngPassword!2026");
        ingestUsage(tokenA, orgAId, customerId, "API_CALLS", 650, startTs.plus(5, ChronoUnit.DAYS));
        outboxRelay.pollAndDispatchOnce();
        refreshWorker.processRefreshBatch();

        // Advance past period end -> finalize invoice -> triggers invoice.finalised event!
        MutableClockConfig.NOW.set(startTs.plus(32, ChronoUnit.DAYS));
        tokenA = login(emailA, "Str0ngPassword!2026");
        tokenB = login(emailB, "Str0ngPassword!2026");
        subscriptionBatchProcessor.processDueBatch();
        triggerBillingRun(tokenA, orgAId, customerId, subId);

        List<InvoiceEntity> orgInvoices = invoiceRepository
                .findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(orgAId, customerId);
        assertThat(orgInvoices).hasSize(1);
        InvoiceEntity finalizedInvoice = orgInvoices.get(0);
        BigDecimal origGrandTotal = finalizedInvoice.getGrandTotalAmount();

        // Trigger failed payment -> emits payment.failed event!
        scenarioRegistry.registerRule(finalizedInvoice.getId(), null, null, 1,
                PaymentProviderOutcome.INSUFFICIENT_FUNDS, "Declined card");
        mockMvc.perform(post("/api/v1/payments/invoices/" + finalizedInvoice.getId() + "/pay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "pay-fail-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"));

        // 3. Deliver due webhooks and verify HMAC-SHA256 signatures across all three required event types
        // payment.failed is fanned out by an async @ApplicationModuleListener, so poll the
        // dispatcher until every expected event type has been delivered (dispatch is idempotent).
        int delivered = 0;
        long deadline = System.currentTimeMillis() + 10_000;
        while (true) {
            delivered += webhookDeliveryService.dispatchDueDeliveriesGlobally().succeededCount();
            List<String> receivedTypes = received.stream().map(CapturedWebhook::eventType).toList();
            boolean allPresent = receivedTypes.contains("invoice.finalised")
                    && receivedTypes.contains("payment.failed")
                    && receivedTypes.contains("usage.threshold_reached");
            if (allPresent || System.currentTimeMillis() >= deadline) {
                assertThat(delivered).isGreaterThanOrEqualTo(3);
                assertThat(receivedTypes).contains("invoice.finalised", "payment.failed", "usage.threshold_reached");
                break;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        for (CapturedWebhook hook : received) {
            assertThat(hmacSigner.verifySignature(
                    v1Secret, hook.signature(), hook.rawBody(), MutableClockConfig.NOW.get().getEpochSecond(), 300).valid())
                    .isTrue();
        }

        // 4. Rotate secret (24h grace) and manually replay an invoice delivery verifying v2 HMAC + identical payload
        MvcResult rotRes = mockMvc.perform(post("/api/v1/customer/webhook-endpoints/" + endpointId + "/rotate-secret")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"graceHours\":24,\"reason\":\"Routine quarterly rotation\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretVersion").value(2))
                .andReturn();
        String v2Secret = objectMapper.readTree(rotRes.getResponse().getContentAsString()).get("signingSecret").asText();

        CapturedWebhook invoiceHook = received.stream()
                .filter(h -> "invoice.finalised".equals(h.eventType()))
                .findFirst().orElseThrow();
        UUID invoiceDeliveryId = UUID.fromString(invoiceHook.deliveryId());

        received.clear();
        mockMvc.perform(post("/api/v1/customer/webhook-deliveries/" + invoiceDeliveryId + "/replay")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", "replay-it-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Verify rotated v2 signature\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery.status").value("SUCCEEDED"));

        assertThat(received).hasSize(1);
        CapturedWebhook replayedHook = received.get(0);
        assertThat(replayedHook.eventId()).isEqualTo(invoiceHook.eventId());
        assertThat(replayedHook.rawBody()).isEqualTo(invoiceHook.rawBody());
        assertThat(hmacSigner.verifySignature(
                v2Secret, replayedHook.signature(), replayedHook.rawBody(), MutableClockConfig.NOW.get().getEpochSecond(), 300).valid())
                .isTrue();
        assertThat(replayRepository.findByWebhookDeliveryIdOrderByRequestedAtDesc(invoiceDeliveryId)).hasSize(1);

        // 5. Execute Historical Pricing Plan Simulation against Growth Plan (600 + (500-100)*0.50 + 150*0.25 = 837.50 pre-tax, +15% VAT = 963.125 -> 963.13)
        MvcResult simRes = mockMvc.perform(post("/api/v1/admin/pricing-simulations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "originalInvoiceId": "%s",
                                  "alternativePricingPlanVersionId": "%s",
                                  "includeTaxComparison": true,
                                  "notes": "Evaluate Growth graduated tier migration"
                                }
                                """.formatted(finalizedInvoice.getId(), growthPlanVerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.originalComparableSubtotal").value(1050.0))
                .andExpect(jsonPath("$.simulatedComparableSubtotal").value(837.5))
                .andReturn();
        UUID simId = UUID.fromString(objectMapper.readTree(simRes.getResponse().getContentAsString()).get("id").asText());

        // Rerun simulation creates child simulation record linking parentSimulationId
        mockMvc.perform(post("/api/v1/admin/pricing-simulations/" + simId + "/rerun?notes=Audit+rerun")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentSimulationId").value(simId.toString()));

        // Tenant B cannot view Tenant A simulations
        mockMvc.perform(get("/api/v1/admin/pricing-simulations/" + simId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().is4xxClientError());

        // Finalized invoice, invoice lines, and subscription remain 100% immutable!
        InvoiceEntity unchanged = invoiceRepository.findById(finalizedInvoice.getId()).orElseThrow();
        assertThat(unchanged.getGrandTotalAmount()).isEqualByComparingTo(origGrandTotal);
        assertThat(unchanged.getPricingPlanVersionId()).isEqualTo(starterPlanVerId);
        assertThat(invoiceLineRepository.findByInvoiceIdOrderByLineNumberAsc(unchanged.getId())).hasSize(2);
        assertThat(subscriptionRepository.findById(subId).orElseThrow().getPricingPlanVersionId())
                .isEqualTo(starterPlanVerId);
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

    private UUID createAndPublishFlatPlusPerUnitPlan(
            String token, UUID orgId, UUID metricId, String flatFee, String unitRate) throws Exception {
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"STR-" + UUID.randomUUID().toString().substring(0, 6) + "\",\"name\":\"Starter\",\"currency\":\"BDT\"}"))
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
                                      "taxable": true,
                                      "configuration": { "flatAmount": %s }
                                    },
                                    {
                                      "sortOrder": 2,
                                      "displayName": "API Calls",
                                      "chargeType": "PER_UNIT",
                                      "metricId": "%s",
                                      "metricCode": "API_CALLS",
                                      "proratable": false,
                                      "taxable": true,
                                      "configuration": { "unitPrice": %s }
                                    }
                                  ]
                                }
                                """.formatted(flatFee, metricId, unitRate)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID verId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk());
        return verId;
    }

    private UUID createAndPublishGraduatedGrowthPlan(
            String token, UUID orgId, UUID metricId, String flatFee) throws Exception {
        MvcResult planRes = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"GRW-" + UUID.randomUUID().toString().substring(0, 6) + "\",\"name\":\"Growth\",\"currency\":\"BDT\"}"))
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
                                      "taxable": true,
                                      "configuration": { "flatAmount": %s }
                                    },
                                    {
                                      "sortOrder": 2,
                                      "displayName": "API Calls",
                                      "chargeType": "GRADUATED_TIER",
                                      "metricId": "%s",
                                      "metricCode": "API_CALLS",
                                      "proratable": false,
                                      "taxable": true,
                                      "configuration": {},
                                      "tiers": [
                                        { "tierIndex": 1, "lowerBound": 0, "upperBound": 400, "unitPrice": 0.50 },
                                        { "tierIndex": 2, "lowerBound": 400, "unitPrice": 0.25 }
                                      ],
                                      "freeAllowance": { "allowanceQuantity": 100, "windowGranularity": "MONTHLY", "rolloverAllowed": false }
                                    }
                                  ]
                                }
                                """.formatted(flatFee, metricId)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID verId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString()))
                .andExpect(status().isOk());
        return verId;
    }

    private void createVatRule(String token, UUID orgId, String code, String rate, Instant from) throws Exception {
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
                .andExpect(status().isCreated());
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

    private record CapturedWebhook(
            String rawBody,
            String eventId,
            String eventType,
            String timestamp,
            String signature,
            String deliveryId
    ) {
    }
}
