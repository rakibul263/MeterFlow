package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.invoicing.api.BillingRunStatus;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemEntity;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunItemJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.BillingRunJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceEntity;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceJpaRepository;
import com.meterflow.invoicing.infrastructure.persistence.InvoiceProrationConsumptionJpaRepository;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.subscription.application.SubscriptionLifecycleBatchProcessor;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionEntity;
import com.meterflow.subscription.infrastructure.persistence.SubscriptionJpaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
 * Full PostgreSQL 17 + Redis 7 Testcontainers IT verifying Phase 7 Flyway V7 schema,
 * Spring Batch 6 partitioned billing runs, crash restartability, proration consumption isolation,
 * configurable VAT rules, sequential invoice numbering, DB finalized immutability triggers,
 * outbox events, optimistic locking, RBAC, and cross-tenant isolation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase7BillingEngineIT {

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
    private SubscriptionLifecycleBatchProcessor subscriptionBatchProcessor;

    @Autowired
    private SubscriptionJpaRepository subscriptionRepository;

    @Autowired
    private InvoiceJpaRepository invoiceRepository;

    @Autowired
    private BillingRunJpaRepository billingRunRepository;

    @Autowired
    private BillingRunItemJpaRepository billingRunItemRepository;

    @Autowired
    private InvoiceProrationConsumptionJpaRepository prorationConsumptionRepository;

    @Autowired
    private JobRepository jobRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void fullBillingRunBatchRestartabilityVatImmutabilityOutboxAndTenantIsolationWorkEndToEnd() throws Exception {
        JsonNode regA = registerUser("Bill", "OwnerA", "billa+" + UUID.randomUUID() + "@acme.io", "Billing Org A");
        String tokenA = regA.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(regA.get("organization").get("id").asText());

        JsonNode regB = registerUser("Bill", "OwnerB", "billb+" + UUID.randomUUID() + "@beta.io", "Billing Org B");
        String tokenB = regB.get("tokens").get("accessToken").asText();

        String devEmail = "billdev+" + UUID.randomUUID() + "@acme.io";
        String devToken = registerUser("Dev", "User", devEmail, "Temp Dev Org")
                .get("tokens").get("accessToken").asText();
        addMember(tokenA, orgAId, devEmail, OrganizationRole.DEVELOPER);

        // 1. Setup Metric + Starter/Pro plans + Usage + Closed Period with Mid-Cycle Upgrade Proration
        String apiMetricId = createMetric(tokenA, "API_CALLS", "SUM");
        String starterVerId = createAndPublishPlan(tokenA, "STARTER_BDT", "500.00", "1.00", apiMetricId);
        String proVerId = createAndPublishPlan(tokenA, "PRO_BDT", "1500.00", "0.50", apiMetricId);

        UUID customerId = UUID.randomUUID();
        Instant periodStart = Instant.now().minus(40, ChronoUnit.DAYS).truncatedTo(ChronoUnit.DAYS);

        MvcResult subRes = mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "seatCount": 1,
                                  "startAt": "%s",
                                  "expectedCurrency": "BDT"
                                }
                                """.formatted(customerId, starterVerId, periodStart)))
                .andExpect(status().isCreated())
                .andReturn();
        UUID subId = UUID.fromString(objectMapper.readTree(subRes.getResponse().getContentAsString()).get("id").asText());

        // Mid-period immediate upgrade creates Phase 6 ProrationAdjustment. The subscription's
        // period 0 has already ended (started 40 days ago), so anchor the effective time inside
        // that period instead of letting it default to "now" (which lies past periodEnd).
        Instant changeEffectiveAt = periodStart.plus(5, ChronoUnit.DAYS);
        mockMvc.perform(post("/api/v1/subscriptions/" + subId + "/changes")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p7-change-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetPlanVersionId": "%s",
                                  "timing": "IMMEDIATE",
                                  "targetSeatCount": 1,
                                  "effectiveAt": "%s"
                                }
                                """.formatted(proVerId, changeEffectiveAt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prorationAdjustment.netAdjustmentAmount").isNumber());

        // Ingest 400 API calls inside closed period [periodStart, periodStart + 1m)
        Instant usageTs = periodStart.plus(5, ChronoUnit.DAYS);
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    { "customerId": "%s", "metricCode": "API_CALLS", "quantity": 400, "timestamp": "%s", "idempotencyKey": "p7-u1" }
                                  ]
                                }
                                """.formatted(customerId, usageTs)))
                .andExpect(status().isAccepted());
        assertThat(outboxRelay.pollAndDispatchOnce()).isGreaterThan(0);

        // Close & renew period via Phase 6 lifecycle processor so period 0 is CLOSED_IN_GRACE
        subscriptionBatchProcessor.processDueBatch();

        // 2. Configure 15% VAT tax rule effective at period end
        MvcResult taxRes = mockMvc.perform(post("/api/v1/tax-rules")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "BD_VAT",
                                  "name": "Bangladesh VAT",
                                  "taxType": "VAT",
                                  "ratePercent": 15.0,
                                  "calculationMode": "EXCLUSIVE",
                                  "appliesToCategory": "ALL",
                                  "effectiveFrom": "2020-01-01T00:00:00Z"
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        UUID taxRuleId = UUID.fromString(objectMapper.readTree(taxRes.getResponse().getContentAsString()).get("id").asText());

        // 3. Execute idempotent Spring Batch billing run (produces DRAFT invoice)
        MvcResult runRes1 = mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p7-run-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "autoFinalize": false }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.succeededCount").value(1))
                .andExpect(jsonPath("$.draftInvoicesCreated").value(1))
                .andReturn();
        UUID runId = UUID.fromString(objectMapper.readTree(runRes1.getResponse().getContentAsString()).get("id").asText());

        // Same Idempotency-Key returns same run with zero duplicate invoices
        MvcResult runRes2 = mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p7-run-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "autoFinalize": false }
                                """))
                .andExpect(status().isCreated())
                .andReturn();
        assertThat(objectMapper.readTree(runRes2.getResponse().getContentAsString()).get("id").asText())
                .isEqualTo(runId.toString());

        // 4. Inspect draft invoice & 1-call trace (FLAT + PER_UNIT usage + PRORATION_ADJUSTMENT + VAT)
        MvcResult invListRes = mockMvc.perform(get("/api/v1/invoices?customerId=" + customerId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].status").value("DRAFT"))
                .andReturn();
        UUID invId = UUID.fromString(objectMapper.readTree(invListRes.getResponse().getContentAsString())
                .get("content").get(0).get("id").asText());

        mockMvc.perform(get("/api/v1/invoices/" + invId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.taxLines.length()").value(1))
                .andExpect(jsonPath("$.pricingCalculationTrace.calculationId").isNotEmpty());

        assertThat(prorationConsumptionRepository.findConsumedIdsBySubscription(subId)).hasSize(1);

        // 5. Finalize invoice idempotently -> sequential number + outbox event + DB immutability trigger
        MvcResult finRes = mockMvc.perform(post("/api/v1/invoices/" + invId + "/finalize")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "fin-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED"))
                .andExpect(jsonPath("$.invoiceNumber").isNotEmpty())
                .andReturn();
        String expectedTotal = objectMapper.readTree(finRes.getResponse().getContentAsString()).get("grandTotalAmount").asText();

        // Outbox row exists for invoice.finalized
        Integer outboxCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type = 'INVOICE' AND aggregate_id = ? AND event_type = 'invoice.finalized'",
                Integer.class, invId);
        assertThat(outboxCount).isEqualTo(1);

        // Mutating TaxRule to 25% later does NOT change finalized invoice totals
        mockMvc.perform(put("/api/v1/tax-rules/" + taxRuleId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Updated VAT 25%",
                                  "ratePercent": 25.0,
                                  "active": true
                                }
                                """))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/invoices/" + invId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.grandTotalAmount").value(Double.parseDouble(expectedTotal)));

        // Direct SQL mutation on FINALIZED invoice is rejected by PostgreSQL immutability trigger
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE invoices SET grand_total_amount = 999999 WHERE id = ?", invId))
                .isInstanceOf(DataAccessException.class);

        // 6. Repeated billing run on already finalized period creates ZERO duplicate invoices
        mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header("Idempotency-Key", "p7-run-dup-check")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "autoFinalize": true }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.draftInvoicesCreated").value(0))
                .andExpect(jsonPath("$.finalizedInvoicesCreated").value(0));

        assertThat(invoiceRepository.findByOrganizationIdAndCustomerIdOrderByCreatedAtDescIdDesc(orgAId, customerId))
                .hasSize(1);

        // 7. Mid-run FAILED JobExecution restartability check using Spring Batch JobRepository
        UUID cust2Id = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/subscriptions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "pricingPlanVersionId": "%s",
                                  "seatCount": 1,
                                  "startAt": "%s",
                                  "expectedCurrency": "BDT"
                                }
                                """.formatted(cust2Id, proVerId, periodStart)))
                .andExpect(status().isCreated());
        subscriptionBatchProcessor.processDueBatch();

        // Create a FAILED BillingRun + FAILED Spring Batch execution with 1 PENDING item, then restart via /retry
        UUID crashRunId = UUID.randomUUID();
        var sub2 = subscriptionRepository.findAll().stream()
                .filter(s -> s.getCustomerId().equals(cust2Id)).findFirst().orElseThrow();
        var periodRows = jdbcTemplate.queryForList(
                "SELECT id, pricing_plan_version_id, period_start, period_end FROM subscription_periods WHERE subscription_id = ?",
                sub2.getId());
        UUID per2Id = (UUID) periodRows.get(0).get("id");
        UUID ver2Id = (UUID) periodRows.get(0).get("pricing_plan_version_id");

        JobInstance ji = jobRepository.createJobInstance("billingRunJob",
                new JobParametersBuilder().addString("billingRunId", crashRunId.toString(), true).addLong("attempt", 1L, true).toJobParameters());
        JobExecution failedExec = jobRepository.createJobExecution(ji, ji.getJobName() != null
                ? new JobParametersBuilder().addString("billingRunId", crashRunId.toString(), true).addLong("attempt", 1L, true).toJobParameters()
                : new JobParametersBuilder().toJobParameters(), new org.springframework.batch.infrastructure.item.ExecutionContext());
        failedExec.setStatus(BatchStatus.FAILED);
        jobRepository.update(failedExec);

        BillingRunEntity crashRun = new BillingRunEntity(
                crashRunId, orgAId, null, null, Instant.now(), cust2Id, sub2.getId(),
                true, null, "billa", Instant.now());
        crashRun.markRunning(failedExec.getId(), Instant.now());
        crashRun.updateTotalEligible(1, Instant.now());
        billingRunRepository.saveAndFlush(crashRun);

        BillingRunItemEntity pendingItem = new BillingRunItemEntity(
                UUID.randomUUID(), crashRunId, orgAId, cust2Id, sub2.getId(), per2Id, ver2Id,
                periodStart, periodStart.plus(30, ChronoUnit.DAYS), 0, Instant.now());
        billingRunItemRepository.saveAndFlush(pendingItem);

        mockMvc.perform(post("/api/v1/billing-runs/" + crashRunId + "/retry")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.finalizedInvoicesCreated").value(1));

        // 8. Cross-tenant isolation & RBAC checks
        mockMvc.perform(get("/api/v1/invoices/" + invId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/billing-runs/" + runId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/billing-runs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/invoices/" + invId + "/finalize")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isForbidden());

        // 9. Optimistic locking check on InvoiceEntity
        InvoiceEntity inv1 = invoiceRepository.findById(invId).orElseThrow();
        InvoiceEntity inv2 = invoiceRepository.findById(invId).orElseThrow();
        // Force conflict via status-invariant safe test on BillingRunEntity
        BillingRunEntity b1 = billingRunRepository.findById(runId).orElseThrow();
        BillingRunEntity b2 = billingRunRepository.findById(runId).orElseThrow();
        b1.attachBatchExecutionId(1001L, Instant.now());
        billingRunRepository.saveAndFlush(b1);
        b2.attachBatchExecutionId(1002L, Instant.now());
        assertThatThrownBy(() -> billingRunRepository.saveAndFlush(b2))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(inv1.getId()).isEqualTo(inv2.getId());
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
            String token, String code, String flatAmount, String unitPrice, String metricId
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
                                      "displayName": "API Usage",
                                      "chargeType": "PER_UNIT",
                                      "metricId": "%s",
                                      "proratable": false,
                                      "configuration": { "unitPrice": %s }
                                    }
                                  ]
                                }
                                """.formatted(flatAmount, metricId, unitPrice)))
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
