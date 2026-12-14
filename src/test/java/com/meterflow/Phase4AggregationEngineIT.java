package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.api.AggregationRunStatus;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import com.meterflow.metering.api.WindowGranularity;
import com.meterflow.metering.application.AggregationCatchupService;
import com.meterflow.metering.application.IncrementalAggregationService;
import com.meterflow.metering.application.UsageOutboxRelay;
import com.meterflow.shared.api.ClockProvider;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL + Redis Testcontainers suite verifying Phase 4 aggregation correctness,
 * filter evaluation, late-event attribution, concurrency locking, crash recovery, reconciliation,
 * traceability APIs, and cross-tenant security.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase4AggregationEngineIT {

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

    @TestConfiguration
    static class MutableTimeAndBoundaryHooks {
        static final AtomicReference<Instant> FIXED_CLOCK = new AtomicReference<>(null);
        static final AtomicReference<Instant> PERIOD_CLOSE = new AtomicReference<>(null);

        @Bean
        @Primary
        ClockProvider phase4ClockProvider() {
            return () -> {
                Instant override = FIXED_CLOCK.get();
                return override != null ? override : Instant.now();
            };
        }

        @Bean
        @Primary
        BillingPeriodBoundaryProvider phase4BoundaryProvider() {
            return (orgId, custId, ts) -> {
                Instant close = PERIOD_CLOSE.get();
                return (close != null && ts.isBefore(close)) ? Optional.of(close) : Optional.empty();
            };
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UsageOutboxRelay outboxRelay;

    @Autowired
    private IncrementalAggregationService incrementalService;

    @Autowired
    private AggregationCatchupService catchupService;

    @AfterEach
    void resetHooks() {
        MutableTimeAndBoundaryHooks.FIXED_CLOCK.set(null);
        MutableTimeAndBoundaryHooks.PERIOD_CLOSE.set(null);
    }

    @Test
    void allFiveAggregationAlgorithmsFiltersTraceabilityAndTenantIsolationWorkEndToEnd() throws Exception {
        JsonNode orgAReg = registerUser("Agg", "OwnerA", "agga+" + UUID.randomUUID() + "@acme.io", "Agg Org A");
        String tokenA = orgAReg.get("tokens").get("accessToken").asText();
        UUID orgAId = UUID.fromString(orgAReg.get("organization").get("id").asText());

        JsonNode orgBReg = registerUser("Agg", "OwnerB", "aggb+" + UUID.randomUUID() + "@beta.io", "Agg Org B");
        String tokenB = orgBReg.get("tokens").get("accessToken").asText();

        String devEmail = "aggdev+" + UUID.randomUUID() + "@acme.io";
        String devToken = registerUser("Agg", "Dev", devEmail, "Dev Org")
                .get("tokens").get("accessToken").asText();
        addMember(tokenA, orgAId, devEmail, OrganizationRole.DEVELOPER);

        UUID customerId = UUID.randomUUID();

        // Filtered SUM metric: region == 'asia' AND tier >= 2
        String sumMetricId = createFilteredMetric(tokenA, "ASIA_TOKENS", "SUM", null);
        String countMetricId = createMetric(tokenA, "API_CALLS", "COUNT", null);
        String maxMetricId = createMetric(tokenA, "PEAK_STORAGE", "MAXIMUM", null);
        String uniqueMetricId = createMetric(tokenA, "UNIQUE_USERS", "UNIQUE_COUNT", "actor");
        String latestMetricId = createMetric(tokenA, "ACTIVE_SEATS", "LATEST_VALUE", null);

        Instant baseTs = Instant.now().truncatedTo(ChronoUnit.MINUTES).minusSeconds(120);

        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    { "customerId": "%s", "metricCode": "ASIA_TOKENS", "quantity": 10.500, "timestamp": "%s", "idempotencyKey": "a-sum-1", "properties": { "region": "asia", "tier": 2 } },
                                    { "customerId": "%s", "metricCode": "ASIA_TOKENS", "quantity": 99.999, "timestamp": "%s", "idempotencyKey": "a-sum-filtered", "properties": { "region": "eu", "tier": 2 } },
                                    { "customerId": "%s", "metricCode": "ASIA_TOKENS", "quantity": 15.250, "timestamp": "%s", "idempotencyKey": "a-sum-2", "properties": { "region": "asia", "tier": 3 } },
                                    { "customerId": "%s", "metricCode": "API_CALLS", "quantity": 500, "timestamp": "%s", "idempotencyKey": "a-cnt-1" },
                                    { "customerId": "%s", "metricCode": "API_CALLS", "quantity": 25, "timestamp": "%s", "idempotencyKey": "a-cnt-2" },
                                    { "customerId": "%s", "metricCode": "PEAK_STORAGE", "quantity": 120.5, "timestamp": "%s", "idempotencyKey": "a-max-1" },
                                    { "customerId": "%s", "metricCode": "PEAK_STORAGE", "quantity": 450.75, "timestamp": "%s", "idempotencyKey": "a-max-2" },
                                    { "customerId": "%s", "metricCode": "UNIQUE_USERS", "quantity": 1, "timestamp": "%s", "idempotencyKey": "a-uniq-1", "properties": { "actor": "user-1" } },
                                    { "customerId": "%s", "metricCode": "UNIQUE_USERS", "quantity": 1, "timestamp": "%s", "idempotencyKey": "a-uniq-2", "properties": { "actor": "user-1" } },
                                    { "customerId": "%s", "metricCode": "UNIQUE_USERS", "quantity": 1, "timestamp": "%s", "idempotencyKey": "a-uniq-3", "properties": { "actor": 123 } },
                                    { "customerId": "%s", "metricCode": "UNIQUE_USERS", "quantity": 1, "timestamp": "%s", "idempotencyKey": "a-uniq-4", "properties": { "actor": "123" } },
                                    { "customerId": "%s", "metricCode": "ACTIVE_SEATS", "quantity": 42, "timestamp": "%s", "idempotencyKey": "a-lat-new" },
                                    { "customerId": "%s", "metricCode": "ACTIVE_SEATS", "quantity": 18, "timestamp": "%s", "idempotencyKey": "a-lat-old" }
                                  ]
                                }
                                """.formatted(
                                customerId, baseTs,
                                customerId, baseTs.plusSeconds(1),
                                customerId, baseTs.plusSeconds(2),
                                customerId, baseTs,
                                customerId, baseTs.plusSeconds(1),
                                customerId, baseTs,
                                customerId, baseTs.plusSeconds(1),
                                customerId, baseTs,
                                customerId, baseTs.plusSeconds(1),
                                customerId, baseTs.plusSeconds(2),
                                customerId, baseTs.plusSeconds(3),
                                customerId, baseTs.plusSeconds(30),
                                customerId, baseTs.plusSeconds(10)
                        )))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(13));

        // Relay outbox -> incremental aggregation consumes UsageEventAccepted
        int dispatched = outboxRelay.pollAndDispatchOnce();
        assertThat(dispatched).isGreaterThan(0);

        // Verify DAILY aggregation results
        MvcResult listRes = mockMvc.perform(get("/api/v1/usage/aggregations?granularity=DAILY&size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode content = objectMapper.readTree(listRes.getResponse().getContentAsString()).get("content");
        assertThat(content.size()).isEqualTo(5);

        String sumAggId = findAggIdByMetric(content, "ASIA_TOKENS");
        assertAggValue(tokenA, sumAggId, "25.75", 2);
        assertAggValue(tokenA, findAggIdByMetric(content, "API_CALLS"), "2", 2);
        assertAggValue(tokenA, findAggIdByMetric(content, "PEAK_STORAGE"), "450.75", 2);
        assertAggValue(tokenA, findAggIdByMetric(content, "UNIQUE_USERS"), "3", 4);
        assertAggValue(tokenA, findAggIdByMetric(content, "ACTIVE_SEATS"), "42", 2);

        // Traceability API shows filter snapshot, revisions, and source events (including filtered-out trace)
        mockMvc.perform(get("/api/v1/usage/aggregations/" + sumAggId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedFilters.length()").value(2))
                .andExpect(jsonPath("$.revisionHistory.length()").isNotEmpty())
                .andExpect(jsonPath("$.sourceEvents.content.length()").value(3));

        // Cross-tenant access blocked + DEVELOPER blocked from /recompute
        mockMvc.perform(get("/api/v1/usage/aggregations/" + sumAggId + "/trace")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/v1/usage/aggregations/" + sumAggId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgAId.toString()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgAId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "metricId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "2026-12-08T00:00:00Z",
                                  "windowEnd": "2026-12-09T00:00:00Z"
                                }
                                """.formatted(customerId, sumMetricId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void concurrentUpdatesIdempotentReplayLateCorrectionAndReconciliationWorkSafely() throws Exception {
        String email = "conc+" + UUID.randomUUID() + "@acme.io";
        JsonNode reg = registerUser("Conc", "Owner", email, "Conc Org");
        String token = reg.get("tokens").get("accessToken").asText();
        UUID orgId = UUID.fromString(reg.get("organization").get("id").asText());
        UUID customerId = UUID.randomUUID();
        UUID metricId = UUID.fromString(createMetric(token, "CONC_TOKENS", "SUM", null));

        Instant dayBase = Instant.now().truncatedTo(ChronoUnit.DAYS);
        Instant periodClose = dayBase.plus(Duration.ofHours(6));
        MutableTimeAndBoundaryHooks.PERIOD_CLOSE.set(periodClose);

        // Ingest 4 on-time events (quantity=10 each) with FIXED_CLOCK before periodClose.
        // Access tokens are validated against the same business clock, so re-authenticate
        // at the frozen time instead of reusing a token minted at a different instant.
        MutableTimeAndBoundaryHooks.FIXED_CLOCK.set(periodClose.minusSeconds(30));
        token = login(email, "Strong-Member-Password-2026!");
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    { "customerId": "%s", "metricCode": "CONC_TOKENS", "quantity": 10, "timestamp": "%s", "idempotencyKey": "c-1" },
                                    { "customerId": "%s", "metricCode": "CONC_TOKENS", "quantity": 10, "timestamp": "%s", "idempotencyKey": "c-2" },
                                    { "customerId": "%s", "metricCode": "CONC_TOKENS", "quantity": 10, "timestamp": "%s", "idempotencyKey": "c-3" },
                                    { "customerId": "%s", "metricCode": "CONC_TOKENS", "quantity": 10, "timestamp": "%s", "idempotencyKey": "c-4" }
                                  ]
                                }
                                """.formatted(
                                customerId, periodClose.minusSeconds(120),
                                customerId, periodClose.minusSeconds(90),
                                customerId, periodClose.minusSeconds(60),
                                customerId, periodClose.minusSeconds(40)
                        )))
                .andExpect(status().isAccepted());

        var eventIds = jdbcTemplate.queryForList(
                "SELECT id FROM usage_events WHERE organization_id = ? ORDER BY event_timestamp ASC",
                UUID.class, orgId);
        assertThat(eventIds).hasSize(4);

        // Concurrently apply all 4 events across 4 worker threads + duplicate replay -> total MUST be exactly 40
        var pool = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch ready = new CountDownLatch(4);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = eventIds.stream()
                    .map(id -> pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        incrementalService.processEventId(id);
                        return null;
                    }))
                    .toList();
            ready.await();
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }

        // Replay event #0 a second time idempotently -> sum stays 40
        incrementalService.processEventId(eventIds.get(0));

        // Now ingest a late event within 72h grace (event_timestamp in same day, ingested_at = periodClose + 24h)
        MutableTimeAndBoundaryHooks.FIXED_CLOCK.set(periodClose.plus(Duration.ofHours(24)));
        token = login(email, "Strong-Member-Password-2026!");
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    { "customerId": "%s", "metricCode": "CONC_TOKENS", "quantity": 20, "timestamp": "%s", "idempotencyKey": "c-late" }
                                  ]
                                }
                                """.formatted(customerId, periodClose.minusSeconds(20))))
                .andExpect(status().isAccepted());

        // Use crash-recovery catchup pass to process late event -> 40 + 20 = 60 + LATE_EVENT_CORRECTION revision
        int caughtUp = catchupService.runCatchupPass();
        assertThat(caughtUp).isGreaterThanOrEqualTo(1);

        Instant winStart = dayBase;
        Instant winEnd = dayBase.plus(Duration.ofDays(1));

        BigDecimal correctedVal = jdbcTemplate.queryForObject(
                """
                SELECT aggregated_value FROM usage_aggregations
                WHERE organization_id = ? AND customer_id = ? AND metric_definition_id = ?
                  AND granularity = 'DAILY' AND window_start = ?
                """,
                BigDecimal.class, orgId, customerId, metricId, java.sql.Timestamp.from(winStart));
        assertThat(correctedVal).isEqualByComparingTo("60");

        // Artificially tamper DB row to 999 to verify read-only reconciliation detects mismatch without overwriting
        jdbcTemplate.update(
                "UPDATE usage_aggregations SET aggregated_value = 999 WHERE organization_id = ? AND granularity = 'DAILY'",
                orgId);

        MvcResult reconRes = mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "metricId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "%s",
                                  "windowEnd": "%s",
                                  "reconcileOnly": true,
                                  "applyCorrectionsOnMismatch": false
                                }
                                """.formatted(customerId, metricId, winStart, winEnd)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(AggregationRunStatus.COMPLETED_WITH_MISMATCHES.name()))
                .andExpect(jsonPath("$.mismatchCount").value(1))
                .andExpect(jsonPath("$.mismatches[0].corrected").value(false))
                .andReturn();
        assertThat(reconRes.getResponse().getContentAsString()).contains("999");

        // Now run controlled correction -> restores exact 60 and creates RECONCILIATION_CORRECTION revision
        mockMvc.perform(post("/api/v1/usage/aggregations/recompute")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "metricId": "%s",
                                  "granularity": "DAILY",
                                  "windowStart": "%s",
                                  "windowEnd": "%s",
                                  "reconcileOnly": true,
                                  "applyCorrectionsOnMismatch": true
                                }
                                """.formatted(customerId, metricId, winStart, winEnd)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(AggregationRunStatus.COMPLETED_WITH_MISMATCHES.name()))
                .andExpect(jsonPath("$.mismatches[0].corrected").value(true))
                .andExpect(jsonPath("$.result.aggregatedValue").value(60));
    }

    private String findAggIdByMetric(JsonNode array, String metricCode) {
        for (JsonNode n : array) {
            if (metricCode.equals(n.get("metricCode").asText())) {
                return n.get("id").asText();
            }
        }
        throw new AssertionError("Missing aggregation for " + metricCode);
    }

    private void assertAggValue(String token, String aggId, String expectedVal, long expectedCount) throws Exception {
        mockMvc.perform(get("/api/v1/usage/aggregations/" + aggId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventCount").value(expectedCount));
        BigDecimal actual = new BigDecimal(
                objectMapper.readTree(
                                mockMvc.perform(get("/api/v1/usage/aggregations/" + aggId)
                                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                                        .andReturn().getResponse().getContentAsString())
                        .get("aggregatedValue").asText());
        assertThat(actual).isEqualByComparingTo(expectedVal);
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

    private String createFilteredMetric(String token, String code, String aggType, String prop) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "%s",
                                  "unit": "u",
                                  "aggregationType": "%s",
                                  "filters": [
                                    { "propertyName": "region", "propertyType": "STRING", "operator": "EQUALS", "value": "asia" },
                                    { "propertyName": "tier", "propertyType": "NUMBER", "operator": "GREATER_THAN_OR_EQUAL", "value": 2 }
                                  ]
                                }
                                """.formatted(code, code, aggType)))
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
