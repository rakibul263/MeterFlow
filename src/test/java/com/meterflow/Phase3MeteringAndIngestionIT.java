package com.meterflow;

import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.UsageEventAccepted;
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
import org.springframework.context.event.EventListener;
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
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Full PostgreSQL + Redis Testcontainers integration suite for Phase 3 Metric Catalogue & Usage Event Ingestion.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Phase3MeteringAndIngestionIT {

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
    static class MutableMeteringHooks {
        static final AtomicReference<Instant> FIXED_CLOCK = new AtomicReference<>(null);
        static final AtomicReference<Instant> PERIOD_CLOSE = new AtomicReference<>(null);
        static final List<UsageEventAccepted> CAPTURED_EVENTS = new CopyOnWriteArrayList<>();

        @Bean
        @Primary
        ClockProvider controllableClockProvider() {
            return () -> {
                Instant override = FIXED_CLOCK.get();
                return override != null ? override : Instant.now();
            };
        }

        @Bean
        @Primary
        BillingPeriodBoundaryProvider controllableBoundaryProvider() {
            return (orgId, custId, eventTs) -> {
                Instant closeAt = PERIOD_CLOSE.get();
                return (closeAt != null && eventTs.isBefore(closeAt))
                        ? Optional.of(closeAt)
                        : Optional.empty();
            };
        }

        @EventListener
        void onUsageAccepted(UsageEventAccepted event) {
            CAPTURED_EVENTS.add(event);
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

    @AfterEach
    void resetHooks() {
        MutableMeteringHooks.FIXED_CLOCK.set(null);
        MutableMeteringHooks.PERIOD_CLOSE.set(null);
        MutableMeteringHooks.CAPTURED_EVENTS.clear();
    }

    @Test
    void metricCatalogueLifecycleAndCrossTenantIsolation() throws Exception {
        JsonNode orgAReg = registerUser("Metric", "OwnerA", "metrica+" + UUID.randomUUID() + "@acme.io", "Metric Org A");
        String tokenA = orgAReg.get("tokens").get("accessToken").asText();
        String orgAId = orgAReg.get("organization").get("id").asText();

        JsonNode orgBReg = registerUser("Metric", "OwnerB", "metricb+" + UUID.randomUUID() + "@beta.io", "Metric Org B");
        String tokenB = orgBReg.get("tokens").get("accessToken").asText();

        // Create metric with filters
        MvcResult createdRes = mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "ai_tokens",
                                  "name": "AI Tokens Consumed",
                                  "unit": "tokens",
                                  "aggregationType": "SUM",
                                  "filters": [
                                    {
                                      "propertyName": "region",
                                      "propertyType": "STRING",
                                      "operator": "IN",
                                      "value": ["asia", "eu"]
                                    },
                                    {
                                      "propertyName": "latency_ms",
                                      "propertyType": "NUMBER",
                                      "operator": "LESS_THAN",
                                      "value": 5000
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("AI_TOKENS"))
                .andExpect(jsonPath("$.organizationId").value(orgAId))
                .andExpect(jsonPath("$.filters.length()").value(2))
                .andReturn();

        String metricId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asText();

        // Duplicate code within same organization rejected with 409
        mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "AI_TOKENS",
                                  "name": "Duplicate Metric",
                                  "unit": "tokens",
                                  "aggregationType": "SUM"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("METRIC_ALREADY_EXISTS"));

        // Org B cannot access Org A's metric (explicit org header -> 403; implicit own org -> 404)
        mockMvc.perform(get("/api/v1/metrics/" + metricId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                        .header("X-Organization-Id", orgAId))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/metrics/" + metricId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isNotFound());

        // List & update metric
        mockMvc.perform(get("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].code").value("AI_TOKENS"));

        mockMvc.perform(patch("/api/v1/metrics/" + metricId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "AI Tokens Updated" }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("AI Tokens Updated"));

        // Archive metric
        mockMvc.perform(post("/api/v1/metrics/" + metricId + "/archive")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.active").value(false));

        // Archived metric rejects edits
        mockMvc.perform(patch("/api/v1/metrics/" + metricId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Cannot Edit Archived" }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("METRIC_ARCHIVED"));
    }

    @Test
    void batchIngestionIdempotencyConflictConcurrencyPrecisionAndOutboxRelay() throws Exception {
        JsonNode orgReg = registerUser("Ingest", "Owner", "ingest+" + UUID.randomUUID() + "@acme.io", "Ingest Org");
        String token = orgReg.get("tokens").get("accessToken").asText();
        UUID orgId = UUID.fromString(orgReg.get("organization").get("id").asText());
        UUID customerId = UUID.fromString("019446a0-1000-7000-8000-000000000099");

        createMetric(token, "STORAGE_GB", "MAXIMUM", null);
        createMetric(token, "ARCHIVED_METRIC", "COUNT", null);

        // 1. Archive ARCHIVED_METRIC
        String archivedId = jdbcTemplate.queryForObject(
                "SELECT id::text FROM metric_definitions WHERE organization_id = ? AND code = 'ARCHIVED_METRIC'",
                String.class, orgId);
        mockMvc.perform(post("/api/v1/metrics/" + archivedId + "/archive")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());

        // 2. Partial batch: 1 accepted with 6 decimals precision, 1 exact duplicate, 1 negative qty, 1 archived metric
        String fixedTs = Instant.now().minusSeconds(30).toString();
        MvcResult partialRes = mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    {
                                      "customerId": "%s",
                                      "metricCode": "STORAGE_GB",
                                      "quantity": 123456.123456,
                                      "timestamp": "%s",
                                      "idempotencyKey": "prec-key-1",
                                      "properties": { "region": "asia", "tier": 2 }
                                    },
                                    {
                                      "customerId": "%s",
                                      "metricCode": "STORAGE_GB",
                                      "quantity": 123456.123456,
                                      "timestamp": "%s",
                                      "idempotencyKey": "prec-key-1",
                                      "properties": { "tier": 2, "region": "asia" }
                                    },
                                    {
                                      "customerId": "%s",
                                      "metricCode": "STORAGE_GB",
                                      "quantity": -5,
                                      "timestamp": "%s",
                                      "idempotencyKey": "bad-qty-key"
                                    },
                                    {
                                      "customerId": "%s",
                                      "metricCode": "ARCHIVED_METRIC",
                                      "quantity": 1,
                                      "timestamp": "%s",
                                      "idempotencyKey": "archived-key"
                                    }
                                  ]
                                }
                                """.formatted(customerId, fixedTs, customerId, fixedTs, customerId, fixedTs, customerId, fixedTs)))
                .andExpect(status().is(207))
                .andExpect(jsonPath("$.status").value("PARTIALLY_ACCEPTED"))
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.duplicates").value(1))
                .andExpect(jsonPath("$.rejected").value(2))
                .andReturn();

        JsonNode partialJson = objectMapper.readTree(partialRes.getResponse().getContentAsString());
        assertThat(partialJson.get("results").get(0).get("status").asText()).isEqualTo("ACCEPTED");
        assertThat(partialJson.get("results").get(1).get("status").asText()).isEqualTo("DUPLICATE");
        assertThat(partialJson.get("results").get(2).get("errorCode").asText()).isEqualTo("QUANTITY_INVALID");
        assertThat(partialJson.get("results").get(3).get("errorCode").asText()).isEqualTo("METRIC_ARCHIVED");

        // Verify persisted decimal scale in PostgreSQL
        BigDecimal storedQty = jdbcTemplate.queryForObject(
                "SELECT quantity FROM usage_events WHERE organization_id = ? AND idempotency_key = 'prec-key-1'",
                BigDecimal.class, orgId);
        assertThat(storedQty).isEqualByComparingTo("123456.123456");

        // 3. Reusing prec-key-1 with changed quantity triggers CONFLICT and leaves original quantity intact
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "events": [
                                    {
                                      "customerId": "%s",
                                      "metricCode": "STORAGE_GB",
                                      "quantity": 999.00,
                                      "timestamp": "%s",
                                      "idempotencyKey": "prec-key-1",
                                      "properties": { "region": "asia", "tier": 2 }
                                    }
                                  ]
                                }
                                """.formatted(customerId, fixedTs)))
                .andExpect(status().is(207))
                .andExpect(jsonPath("$.conflicts").value(1))
                .andExpect(jsonPath("$.results[0].status").value("CONFLICT"))
                .andExpect(jsonPath("$.results[0].errorCode").value("IDEMPOTENCY_CONFLICT"));

        BigDecimal unchangedQty = jdbcTemplate.queryForObject(
                "SELECT quantity FROM usage_events WHERE organization_id = ? AND idempotency_key = 'prec-key-1'",
                BigDecimal.class, orgId);
        assertThat(unchangedQty).isEqualByComparingTo("123456.123456");

        // 4. Full 1,000-event batch succeeds while 1,001 rejects at envelope validation
        String batch1000 = buildBatchJson(customerId, "STORAGE_GB", fixedTs, "bulk1000", 1000);
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch1000))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.accepted").value(1000));

        String batch1001 = buildBatchJson(customerId, "STORAGE_GB", fixedTs, "bulk1001", 1001);
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batch1001))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // 5. Concurrent duplicate requests produce strictly 1 persisted DB record
        String raceKey = "concurrent-race-" + UUID.randomUUID();
        String racePayload = """
                {
                  "events": [
                    {
                      "customerId": "%s",
                      "metricCode": "STORAGE_GB",
                      "quantity": 42.5,
                      "timestamp": "%s",
                      "idempotencyKey": "%s"
                    }
                  ]
                }
                """.formatted(customerId, fixedTs, raceKey);

        var pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            AtomicInteger accepted = new AtomicInteger();
            AtomicInteger dupes = new AtomicInteger();

            Future<?> f1 = pool.submit(() -> {
                ready.countDown();
                go.await();
                MvcResult res = mockMvc.perform(post("/api/v1/usage/events/batch")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(racePayload))
                        .andExpect(status().isAccepted())
                        .andReturn();
                JsonNode j = objectMapper.readTree(res.getResponse().getContentAsString());
                accepted.addAndGet(j.get("accepted").asInt());
                dupes.addAndGet(j.get("duplicates").asInt());
                return null;
            });
            Future<?> f2 = pool.submit(() -> {
                ready.countDown();
                go.await();
                MvcResult res = mockMvc.perform(post("/api/v1/usage/events/batch")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(racePayload))
                        .andExpect(status().isAccepted())
                        .andReturn();
                JsonNode j = objectMapper.readTree(res.getResponse().getContentAsString());
                accepted.addAndGet(j.get("accepted").asInt());
                dupes.addAndGet(j.get("duplicates").asInt());
                return null;
            });

            ready.await();
            go.countDown();
            f1.get();
            f2.get();

            assertThat(accepted.get()).isEqualTo(1);
            assertThat(dupes.get()).isEqualTo(1);

            Integer raceCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM usage_events WHERE organization_id = ? AND idempotency_key = ?",
                    Integer.class, orgId, raceKey);
            assertThat(raceCount).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        // 6. Outbox relay publishes UsageEventAccepted events and transitions outbox_events -> PUBLISHED
        int dispatched = outboxRelay.pollAndDispatchOnce();
        assertThat(dispatched).isGreaterThan(0);
        assertThat(MutableMeteringHooks.CAPTURED_EVENTS).hasSizeGreaterThanOrEqualTo(1002);

        Integer pendingOutbox = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_type = 'USAGE_BATCH' AND status = 'PENDING'",
                Integer.class);
        assertThat(pendingOutbox).isZero();
    }

    @Test
    void lateArrivalsAndRbacRoleSeparationWorkEndToEnd() throws Exception {
        JsonNode ownerReg = registerUser("Late", "Owner", "late+" + UUID.randomUUID() + "@acme.io", "Late Org");
        String ownerToken = ownerReg.get("tokens").get("accessToken").asText();
        UUID orgId = UUID.fromString(ownerReg.get("organization").get("id").asText());
        UUID customerId = UUID.randomUUID();

        createMetric(ownerToken, "API_REQUESTS", "COUNT", null);

        // Register Developer & Viewer users and invite them
        String devEmail = "dev+" + UUID.randomUUID() + "@acme.io";
        String devToken = registerUser("Dev", "User", devEmail, "Dev Org")
                .get("tokens").get("accessToken").asText();
        String viewerEmail = "view+" + UUID.randomUUID() + "@acme.io";
        String viewerToken = registerUser("View", "User", viewerEmail, "Viewer Org")
                .get("tokens").get("accessToken").asText();

        addMember(ownerToken, orgId, devEmail, OrganizationRole.DEVELOPER);
        addMember(ownerToken, orgId, viewerEmail, OrganizationRole.VIEWER);

        // Viewer cannot ingest; Developer cannot create metric
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + viewerToken)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBatchJson(customerId, "API_REQUESTS", Instant.now().toString(), "v-deny", 1)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "DEV_DENY", "name": "Deny", "unit": "u", "aggregationType": "COUNT" }
                                """))
                .andExpect(status().isForbidden());

        // Set controllable period close + clock aligned closely to real JWT validity
        Instant baseNow = Instant.now().truncatedTo(Duration.ofSeconds(1).toMillis() > 0 ? java.time.temporal.ChronoUnit.SECONDS : java.time.temporal.ChronoUnit.SECONDS);
        Instant periodClose = baseNow.minus(Duration.ofHours(72));
        Instant eventTime = periodClose.minus(Duration.ofMinutes(15));
        MutableMeteringHooks.PERIOD_CLOSE.set(periodClose);

        // Event arriving EXACTLY at 72h after periodClose -> LATE_WITHIN_GRACE (queued in outbox!)
        MutableMeteringHooks.FIXED_CLOCK.set(periodClose.plus(Duration.ofHours(72)));
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBatchJson(customerId, "API_REQUESTS", eventTime.toString(), "late-boundary", 1)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.results[0].lateArrivalStatus").value(LateArrivalStatus.LATE_WITHIN_GRACE.name()))
                .andExpect(jsonPath("$.results[0].processingStatus").value(ProcessingStatus.PENDING.name()));

        // Event arriving 72h + 1s after periodClose -> BEYOND_GRACE_WINDOW / EXPIRED_BEYOND_GRACE (quarantined!)
        MutableMeteringHooks.FIXED_CLOCK.set(periodClose.plus(Duration.ofHours(72)).plusSeconds(1));
        mockMvc.perform(post("/api/v1/usage/events/batch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + devToken)
                        .header("X-Organization-Id", orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(buildBatchJson(customerId, "API_REQUESTS", eventTime.toString(), "late-expired", 1)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.results[0].lateArrivalStatus").value(LateArrivalStatus.BEYOND_GRACE_WINDOW.name()))
                .andExpect(jsonPath("$.results[0].processingStatus").value(ProcessingStatus.EXPIRED_BEYOND_GRACE.name()));

        // Verify original eventTimestamp preserved distinct from ingestedAt
        var timestamps = jdbcTemplate.queryForMap(
                "SELECT event_timestamp, ingested_at, processing_status FROM usage_events WHERE organization_id = ? AND idempotency_key = 'late-boundary-0'",
                orgId);
        Instant storedEventTs = ((Timestamp) timestamps.get("event_timestamp")).toInstant();
        Instant storedIngestedAt = ((Timestamp) timestamps.get("ingested_at")).toInstant();
        assertThat(storedEventTs).isEqualTo(eventTime);
        assertThat(storedIngestedAt).isAfter(storedEventTs);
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

    private void createMetric(String token, String code, String aggType, String eventProp) throws Exception {
        String propPart = eventProp == null ? "null" : "\"" + eventProp + "\"";
        mockMvc.perform(post("/api/v1/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "%s",
                                  "name": "%s",
                                  "unit": "units",
                                  "aggregationType": "%s",
                                  "eventProperty": %s
                                }
                                """.formatted(code, code, aggType, propPart)))
                .andExpect(status().isCreated());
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

    private String buildBatchJson(UUID customerId, String metricCode, String timestamp, String prefix, int count) {
        StringBuilder sb = new StringBuilder(count * 128);
        sb.append("{\"events\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"customerId\":\"").append(customerId)
                    .append("\",\"metricCode\":\"").append(metricCode)
                    .append("\",\"quantity\":1,\"timestamp\":\"").append(timestamp)
                    .append("\",\"idempotencyKey\":\"").append(prefix).append('-').append(i).append("\"}");
        }
        sb.append("]}");
        return sb.toString();
    }
}
