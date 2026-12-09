package com.meterflow;

import com.meterflow.customer.api.OrganizationAccessApi;
import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.customer.api.OrganizationRole;
import com.meterflow.metering.api.AggregationType;
import com.meterflow.metering.api.BatchIngestionStatus;
import com.meterflow.metering.api.BatchUsageIngestionRequest;
import com.meterflow.metering.api.EventIngestionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UsageEventItemRequest;
import com.meterflow.metering.application.BatchIngestionService;
import com.meterflow.metering.application.IngestionMetrics;
import com.meterflow.metering.application.LateArrivalClassifier;
import com.meterflow.metering.application.MeterFlowIngestionProperties;
import com.meterflow.metering.application.OrganizationContextResolver;
import com.meterflow.metering.domain.CanonicalEventHasher;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.PropertyValidator;
import com.meterflow.metering.infrastructure.JdbcUsageEventStore;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventBatchJpaRepository;
import com.meterflow.shared.api.AuthenticatedActor;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CurrentActorAccessor;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.PlatformRole;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit test verifying BatchIngestionService partial-acceptance orchestration, intra-batch
 * duplicate/conflict detection, DB conflict readback, and chunked outbox queuing.
 */
class BatchIngestionServiceTest {

    @Test
    void processesMixedAcceptedDuplicateConflictAndRejectedItemsInSingleBatch() {
        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID activeMetricId = UUID.randomUUID();
        UUID existingEventId = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-08T10:30:00Z");

        CurrentActorAccessor actorAccessor = mock(CurrentActorAccessor.class);
        when(actorAccessor.getRequiredActor()).thenReturn(new AuthenticatedActor(userId, "dev@acme.io", PlatformRole.USER));

        OrganizationAccessApi orgAccess = mock(OrganizationAccessApi.class);
        when(orgAccess.findActiveOrganizationIds(userId)).thenReturn(List.of(orgId));
        when(orgAccess.requirePermission(orgId, OrganizationPermission.API_INTEGRATION_MANAGE))
                .thenReturn(OrganizationRole.DEVELOPER);

        MeterFlowIngestionProperties props = new MeterFlowIngestionProperties(
                1000, 2_097_152L, 32, 64, 512,
                Duration.ofMinutes(5), Duration.ofHours(72), Duration.ofDays(180),
                250, false, 500L, 50, 5
        );

        MetricDefinitionJpaRepository metricRepo = mock(MetricDefinitionJpaRepository.class);
        MetricDefinition activeMetric = new MetricDefinition(
                activeMetricId, orgId, "ACTIVE_USERS", "ACTIVE_USERS", "Active Users", null,
                "users", AggregationType.UNIQUE_COUNT, "user_id", PropertyDataType.STRING, Map.of(), now);
        when(metricRepo.findByOrganizationIdAndCodeIn(eq(orgId), any())).thenReturn(List.of(activeMetric));

        JdbcUsageEventStore store = mock(JdbcUsageEventStore.class);
        UsageEventBatchJpaRepository batchRepo = mock(UsageEventBatchJpaRepository.class);
        OutboxWriter outboxWriter = mock(OutboxWriter.class);
        ClockProvider clock = () -> now;

        LateArrivalClassifier classifier = new LateArrivalClassifier(
                props, (o, c, ts) -> Optional.empty());
        IngestionMetrics metrics = new IngestionMetrics(new SimpleMeterRegistry());

        BatchIngestionService service = new BatchIngestionService(
                new OrganizationContextResolver(actorAccessor, orgAccess),
                props,
                metricRepo,
                store,
                batchRepo,
                classifier,
                outboxWriter,
                clock,
                new ObjectMapper(),
                metrics
        );

        String ts = "2026-12-08T10:29:00Z";
        var dupProps = PropertyValidator.validateAndCanonicalizeProperties(Map.of("user_id", "u-dup"), 32, 64, 512);
        String dupHash = CanonicalEventHasher.computeHash(
                orgId, customerId, "ACTIVE_USERS", BigDecimal.ONE, Instant.parse(ts), dupProps);

        // key-new succeeds DB insert; key-dup collides with identical payload hash; key-conflict collides with altered hash
        when(store.insertBatchReturningInsertedKeys(any())).thenAnswer(inv -> {
            @SuppressWarnings("unchecked")
            List<JdbcUsageEventStore.UsageEventInsertRow> rows = inv.getArgument(0);
            UUID newId = rows.stream()
                    .filter(r -> r.idempotencyKey().equals("key-new"))
                    .findFirst()
                    .map(JdbcUsageEventStore.UsageEventInsertRow::id)
                    .orElseThrow();
            return Map.of("key-new", newId);
        });
        when(store.findExistingByKeys(eq(orgId), any())).thenReturn(Map.of(
                "key-dup", new JdbcUsageEventStore.ExistingEventSnapshot(
                        existingEventId, "key-dup", dupHash, LateArrivalStatus.ON_TIME, ProcessingStatus.PENDING),
                "key-conflict", new JdbcUsageEventStore.ExistingEventSnapshot(
                        UUID.randomUUID(), "key-conflict", "different-hash", LateArrivalStatus.ON_TIME, ProcessingStatus.PENDING)
        ));

        var request = new BatchUsageIngestionRequest(List.of(
                // 0: valid ACCEPTED
                new UsageEventItemRequest(customerId, "ACTIVE_USERS", BigDecimal.ONE, ts, "key-new", Map.of("user_id", "u-1")),
                // 1: intra-batch duplicate of key-new -> DUPLICATE
                new UsageEventItemRequest(customerId, "ACTIVE_USERS", new BigDecimal("1.0"), ts, "key-new", Map.of("user_id", "u-1")),
                // 2: DB exact duplicate -> DUPLICATE
                new UsageEventItemRequest(customerId, "ACTIVE_USERS", BigDecimal.ONE, ts, "key-dup", Map.of("user_id", "u-dup")),
                // 3: DB hash mismatch -> CONFLICT
                new UsageEventItemRequest(customerId, "ACTIVE_USERS", BigDecimal.TEN, ts, "key-conflict", Map.of("user_id", "u-other")),
                // 4: missing UNIQUE_COUNT required property -> REJECTED
                new UsageEventItemRequest(customerId, "ACTIVE_USERS", BigDecimal.ONE, ts, "key-missing-prop", Map.of("region", "asia"))
        ));

        var response = service.ingestBatch(null, request);

        assertThat(response.received()).isEqualTo(5);
        assertThat(response.accepted()).isEqualTo(1);
        assertThat(response.duplicates()).isEqualTo(2);
        assertThat(response.conflicts()).isEqualTo(1);
        assertThat(response.rejected()).isEqualTo(1);
        assertThat(response.status()).isEqualTo(BatchIngestionStatus.PARTIALLY_ACCEPTED);
        assertThat(response.results().get(0).status()).isEqualTo(EventIngestionStatus.ACCEPTED);
        assertThat(response.results().get(1).status()).isEqualTo(EventIngestionStatus.DUPLICATE);
        assertThat(response.results().get(2).status()).isEqualTo(EventIngestionStatus.DUPLICATE);
        assertThat(response.results().get(2).eventId()).isEqualTo(existingEventId);
        assertThat(response.results().get(3).status()).isEqualTo(EventIngestionStatus.CONFLICT);
        assertThat(response.results().get(3).errorCode()).isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(response.results().get(4).status()).isEqualTo(EventIngestionStatus.REJECTED);

        verify(outboxWriter).enqueueAll(argThat(cmds -> cmds.size() == 1));
    }
}

