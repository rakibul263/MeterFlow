package com.meterflow;

import com.meterflow.credits.api.CreditNoteSettlementType;
import com.meterflow.credits.infrastructure.persistence.CreditAccountJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditApplicationJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditGrantJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditLedgerEntryJpaRepository;
import com.meterflow.credits.infrastructure.persistence.CreditNoteJpaRepository;
import com.meterflow.credits.infrastructure.persistence.LateEventAdjustmentJpaRepository;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL 17 + Redis 7 Testcontainers Integration Suite for Phase 8:
 * Flyway V8 migration, append-only ledger triggers, finalized credit-note immutability triggers,
 * FEFO credit application & expiration, credit notes, disputes & correction approvals,
 * 72h late-event historical pricing adjustments, concurrency races, and cross-tenant isolation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase8CreditsEngineIT {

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
    @Autowired private SubscriptionLifecycleBatchProcessor subscriptionBatchProcessor;
    @Autowired private SubscriptionJpaRepository subscriptionRepository;
    @Autowired private InvoiceJpaRepository invoiceRepository;
    @Autowired private CreditAccountJpaRepository accountRepository;
    @Autowired private CreditGrantJpaRepository grantRepository;
    @Autowired private CreditLedgerEntryJpaRepository ledgerRepository;
    @Autowired private CreditApplicationJpaRepository applicationRepository;
    @Autowired private CreditNoteJpaRepository creditNoteRepository;
    @Autowired private LateEventAdjustmentJpaRepository lateAdjustmentRepository;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void fullCreditsCorrectionsConcurrencyImmutabilityAndTenantIsolationWorkEndToEnd() throws Exception {
        // Provision Org A (owner + customer viewer) & Org B (cross-tenant isolation)
        JsonNode regA = registerUser("Cred", "OwnerA", "creda+" + UUID.randomUUID() + "@acme.io", "Credits Org A");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        String viewerEmail = "viewa+" + UUID.randomUUID() + "@acme.io";
        JsonNode regViewer = registerUser("View", "ViewerA", viewerEmail, "ViewerTemp");
        String viewerToken = regViewer.get("tokens").get("accessToken").asText();
        UUID viewerId = UUID.fromString(regViewer.get("user").get("id").asText());
        addMember(tokenA, orgAId, viewerEmail, OrganizationRole.VIEWER);

        JsonNode regB = registerUser("Cred", "OwnerB", "credb+" + UUID.randomUUID() + "@beta.io", "Credits Org B");
        String tokenB = regB.get("tokens").get("accessToken").asText();
        UUID orgBId = UUID.fromString(regB.get("organization").get("id").asText());

        // Setup Metric + 2 Plan Versions + Tax Rule (15% VAT) + Finalized Historical Invoice in Phase 7
        UUID metricId = createMetric(tokenA, orgAId, "API_CALLS");
        UUID planId = createPlan(tokenA, orgAId, "PRO", "Pro BDT", "BDT");
        UUID v1Id = createAndPublishPlanVersion(tokenA, orgAId, planId, metricId, "1000.00", "1.00");
        UUID v2Id = createAndPublishPlanVersion(tokenA, orgAId, planId, metricId, "2500.00", "2.00"); // newer version!

        createTaxRule(tokenA, orgAId, "BD_VAT", "15.0000", Instant.now().minus(60, ChronoUnit.DAYS));

        UUID customerId = UUID.randomUUID();
        // 31-day-old start keeps period 0 just closed (0-3 days ago for 28-31 day months),
        // so the later 100-unit event lands inside the 72h grace window on every run.
        Instant periodStart = Instant.now().minus(31, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        UUID subId = createSubscription(tokenA, orgAId, customerId, v1Id, periodStart);

        // Advance period to closed & ingest 500 API_CALLS in period (500 * 1.00 = 500 usage + 1000 flat = 1500 + 225 VAT = 1725)
        ingestUsage(tokenA, orgAId, customerId, "API_CALLS", 500, periodStart.plus(5, ChronoUnit.DAYS), "e1-" + UUID.randomUUID());
        outboxRelay.pollAndDispatchOnce();
        subscriptionBatchProcessor.processDueBatch();

        UUID billingRunId = triggerBillingRun(tokenA, orgAId, customerId, subId, true);
        List<InvoiceEntity> orgInvoices = invoiceRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(orgAId, customerId);
        assertThat(orgInvoices).hasSize(1);
        InvoiceEntity invoice = orgInvoices.get(0);
        BigDecimal grandTotalBefore = invoice.getGrandTotalAmount();
        assertThat(grandTotalBefore).isEqualByComparingTo("1725.00");

        // Migrate customer to v2 now; later late-event MUST still recalculate against v1!
        upgradeSubscriptionImmediate(tokenA, orgAId, subId, v2Id);

        // 1. Concurrent Grant with same Idempotency-Key -> executes exactly once
        String sameGrantKey = "grant-idem-" + UUID.randomUUID();
        Callable<Integer> grantCall = () -> mockMvc.perform(post("/api/v1/customers/" + customerId + "/credits/grants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .header("Idempotency-Key", sameGrantKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currency": "BDT",
                                  "amount": 500.00,
                                  "category": "PROMOTIONAL",
                                  "reason": "Launch credit"
                                }
                                """))
                .andReturn().getResponse().getStatus();
        List<Integer> grantStatuses = runConcurrently(grantCall, grantCall);
        assertThat(grantStatuses).containsOnly(201);
        assertThat(grantRepository.findAll().stream().filter(g -> g.getCustomerId().equals(customerId)).count()).isEqualTo(1L);

        // 2. Concurrent credit application racing for the single 500 BDT balance -> total applied never exceeds 500!
        Callable<Integer> applyCall = () -> mockMvc.perform(post("/api/v1/invoices/" + invoice.getId() + "/credits/apply")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requestedAmount": 400.00,
                                  "reason": "Concurrent apply check"
                                }
                                """))
                .andReturn().getResponse().getStatus();
        List<Integer> applyStatuses = runConcurrently(applyCall, applyCall);
        assertThat(applyStatuses).containsExactlyInAnyOrder(201, 422);
        assertThat(accountRepository.findByOrganizationIdAndCustomerIdAndCurrency(orgAId, customerId, com.meterflow.shared.domain.CurrencyCode.BDT)
                .orElseThrow().getAvailableBalanceAmount()).isEqualByComparingTo("100.00");

        // Finalized invoice row untouched!
        InvoiceEntity unchangedInvoice = invoiceRepository.findByIdAndOrganizationId(invoice.getId(), orgAId).orElseThrow();
        assertThat(unchangedInvoice.getGrandTotalAmount()).isEqualByComparingTo(grandTotalBefore);

        // 3. Reconcile ledger & verify PostgreSQL immutability trigger on credit_ledger_entries
        mockMvc.perform(post("/api/v1/customers/" + customerId + "/credits/reconcile?currency=BDT")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reconciledMatch").value(true));

        UUID anyLedgerId = ledgerRepository.findAll().get(0).getId();
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE credit_ledger_entries SET amount = 9999 WHERE id = ?", anyLedgerId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "DELETE FROM credit_ledger_entries WHERE id = ?", anyLedgerId))
                .isInstanceOf(DataAccessException.class);

        // 4. Customer VIEWER opens dispute & submits info, BILLING_ADMIN resolves, concurrent correction requests enforce single scope lock
        MvcResult dispRes = mockMvc.perform(post("/api/v1/invoices/" + invoice.getId() + "/disputes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "category": "INCORRECT_USAGE",
                                  "explanation": "Checking spike"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID disputeId = UUID.fromString(objectMapper.readTree(dispRes.getResponse().getContentAsString()).get("id").asText());

        // VIEWER blocked from resolving dispute
        mockMvc.perform(post("/api/v1/disputes/" + disputeId + "/resolve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolutionOutcome\":\"Self resolve\"}"))
                .andExpect(status().isForbidden());

        // Two concurrent correction requests on identical invoice scope -> 1 created (201), 1 rejected (409 DUPLICATE_ACTIVE_CORRECTION)
        Callable<Integer> corrCall = () -> mockMvc.perform(post("/api/v1/correction-requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "invoiceId": "%s",
                                  "disputeId": "%s",
                                  "settlementType": "REFUND_ELIGIBLE",
                                  "proposedSubtotalAmount": 200.00,
                                  "includeHistoricalTax": true,
                                  "reason": "Goodwill refund allowance"
                                }
                                """.formatted(invoice.getId(), disputeId)))
                .andReturn().getResponse().getStatus();
        List<Integer> corrStatuses = runConcurrently(corrCall, corrCall);
        assertThat(corrStatuses).containsExactlyInAnyOrder(201, 409);

        // Approve & execute correction -> creates & finalizes REFUND_ELIGIBLE Credit Note, verify PostgreSQL immutability trigger on credit_notes
        String listCorrJson = mockMvc.perform(get("/api/v1/correction-requests?invoiceId=" + invoice.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andReturn().getResponse().getContentAsString();
        UUID corrId = UUID.fromString(objectMapper.readTree(listCorrJson).get("content").get(0).get("id").asText());

        mockMvc.perform(post("/api/v1/correction-requests/" + corrId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        MvcResult execRes = mockMvc.perform(post("/api/v1/correction-requests/" + corrId + "/execute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXECUTED"))
                .andReturn();
        UUID finalizedCnId = UUID.fromString(objectMapper.readTree(execRes.getResponse().getContentAsString()).get("resultingCreditNoteId").asText());

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE credit_notes SET reason = 'Tampered' WHERE id = ?", finalizedCnId))
                .isInstanceOf(DataAccessException.class);

        // Create Refund Record cleanly on REFUND_ELIGIBLE finalized Credit Note
        mockMvc.perform(post("/api/v1/credit-notes/" + finalizedCnId + "/refund-records")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Customer refund queued for payout module\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECORDED"));

        // 5. Late-event arrival within 72h recalculates against v1 (1.00/call), NEVER v2 (2.00/call)!
        ingestUsage(tokenA, orgAId, customerId, "API_CALLS", 100, periodStart.plus(10, ChronoUnit.DAYS), "late-" + UUID.randomUUID());
        outboxRelay.pollAndDispatchOnce();

        mockMvc.perform(post("/api/v1/late-event-adjustments/evaluate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceId\":\"" + invoice.getId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalPricingPlanVersionId").value(v1Id.toString()))
                .andExpect(jsonPath("$.netSubtotalDelta").value(100.00))
                .andExpect(jsonPath("$.taxDelta").value(15.00))
                .andExpect(jsonPath("$.netTotalDelta").value(115.00));

        // 6. Strict cross-tenant isolation: Org B blocked from Org A resources (404 / empty)
        mockMvc.perform(get("/api/v1/credit-notes/" + finalizedCnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/disputes/" + disputeId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgBId.toString()))
                .andExpect(status().isNotFound());
    }

    private List<Integer> runConcurrently(Callable<Integer> c1, Callable<Integer> c2) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        Future<Integer> f1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            return c1.call();
        });
        Future<Integer> f2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            return c2.call();
        });
        ready.await();
        start.countDown();
        List<Integer> results = List.of(f1.get(), f2.get());
        pool.shutdownNow();
        return results;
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

    private void addMember(String token, UUID orgId, String email, OrganizationRole role) throws Exception {
        mockMvc.perform(post("/api/v1/organizations/" + orgId + "/members")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"role\":\"" + role.name() + "\"}"))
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

    private UUID createPlan(String token, UUID orgId, String code, String name, String currency) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/pricing-plans")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "%s",
                                  "currency": "%s"
                                }
                                """.formatted(code, name, currency)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID createAndPublishPlanVersion(
            String token,
            UUID orgId,
            UUID planId,
            UUID metricId,
            String flatAmount,
            String unitPrice
    ) throws Exception {
        MvcResult verRes = mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "billingCycle": "MONTHLY",
                                  "effectiveFrom": "2026-01-01T00:00:00Z",
                                  "components": [
                                    {
                                      "sortOrder": 1,
                                      "displayName": "Base Fee",
                                      "chargeType": "FLAT_FEE",
                                      "proratable": true,
                                      "taxable": true,
                                      "configuration": {
                                        "flatAmount": %s
                                      }
                                    },
                                    {
                                      "sortOrder": 2,
                                      "displayName": "API Usage",
                                      "chargeType": "PER_UNIT",
                                      "metricId": "%s",
                                      "proratable": false,
                                      "taxable": true,
                                      "configuration": {
                                        "unitPrice": %s
                                      }
                                    }
                                  ]
                                }
                                """.formatted(flatAmount, metricId, unitPrice)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID verId = UUID.fromString(objectMapper.readTree(verRes.getResponse().getContentAsString()).get("id").asText());

        mockMvc.perform(post("/api/v1/pricing-plans/" + planId + "/versions/" + verId + "/publish")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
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
                                  "priorityOrder": 1,
                                  "effectiveFrom": "%s"
                                }
                                """.formatted(code, rate, from.toString())))
                .andExpect(status().isCreated());
    }

    private UUID createSubscription(String token, UUID orgId, UUID customerId, UUID planVersionId, Instant startAt) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "startAt": "%s",
                                  "seatCount": 1
                                }
                                """.formatted(customerId, planVersionId, startAt.toString())))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }

    private void upgradeSubscriptionImmediate(String token, UUID orgId, UUID subId, UUID targetVerId) throws Exception {
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/changes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetPlanVersionId": "%s",
                                  "timing": "IMMEDIATE",
                                  "reason": "Upgrade to v2"
                                }
                                """.formatted(targetVerId)))
                .andExpect(status().isOk());
    }

    private void ingestUsage(String token, UUID orgId, UUID customerId, String metricCode, int qty, Instant ts, String key) throws Exception {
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
                                      "idempotencyKey": "%s",
                                      "properties": {}
                                    }
                                  ]
                                }
                                """.formatted(customerId, metricCode, qty, ts.toString(), key)))
                .andExpect(status().isAccepted());
    }

    private UUID triggerBillingRun(String token, UUID orgId, UUID customerId, UUID subId, boolean autoFinalize) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetCustomerId": "%s",
                                  "targetSubscriptionId": "%s",
                                  "autoFinalize": %s
                                }
                                """.formatted(customerId, subId, autoFinalize)))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asText());
    }
}
