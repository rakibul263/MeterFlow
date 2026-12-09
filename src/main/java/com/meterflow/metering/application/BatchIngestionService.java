package com.meterflow.metering.application;

import com.meterflow.customer.api.OrganizationPermission;
import com.meterflow.metering.api.BatchIngestionResponse;
import com.meterflow.metering.api.BatchIngestionResultItem;
import com.meterflow.metering.api.BatchIngestionStatus;
import com.meterflow.metering.api.BatchUsageIngestionRequest;
import com.meterflow.metering.api.EventIngestionStatus;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.api.PropertyDataType;
import com.meterflow.metering.api.UsageEventItemRequest;
import com.meterflow.metering.domain.CanonicalEventHasher;
import com.meterflow.metering.domain.MetricCodeNormalizer;
import com.meterflow.metering.domain.MetricDefinition;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.metering.domain.PropertyValidator;
import com.meterflow.metering.domain.UsageEventBatch;
import com.meterflow.metering.infrastructure.JdbcUsageEventStore;
import com.meterflow.metering.infrastructure.MetricDefinitionJpaRepository;
import com.meterflow.metering.infrastructure.UsageEventBatchJpaRepository;
import com.meterflow.shared.api.ClockProvider;
import com.meterflow.shared.api.CorrelationContext;
import com.meterflow.shared.api.OutboxCommand;
import com.meterflow.shared.api.OutboxWriter;
import com.meterflow.shared.api.UuidV7Generator;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * High-throughput transactional batch usage event ingestion engine guaranteeing
 * atomic PostgreSQL deduplication, conflict detection, precision preservation,
 * late-arrival classification, and transactional outbox queuing.
 */
@Service
public class BatchIngestionService {

    public static final String OUTBOX_AGGREGATE_TYPE = "USAGE_BATCH";
    public static final String OUTBOX_EVENT_TYPE = "UsageEventsChunkAccepted";
    private static final int SCHEMA_VERSION = 1;
    private static final Logger log = LoggerFactory.getLogger(BatchIngestionService.class);

    private final OrganizationContextResolver organizationContextResolver;
    private final MeterFlowIngestionProperties properties;
    private final MetricDefinitionJpaRepository metricRepository;
    private final JdbcUsageEventStore usageEventStore;
    private final UsageEventBatchJpaRepository batchRepository;
    private final LateArrivalClassifier lateArrivalClassifier;
    private final OutboxWriter outboxWriter;
    private final ClockProvider clockProvider;
    private final ObjectMapper objectMapper;
    private final IngestionMetrics ingestionMetrics;

    public BatchIngestionService(
            OrganizationContextResolver organizationContextResolver,
            MeterFlowIngestionProperties properties,
            MetricDefinitionJpaRepository metricRepository,
            JdbcUsageEventStore usageEventStore,
            UsageEventBatchJpaRepository batchRepository,
            LateArrivalClassifier lateArrivalClassifier,
            OutboxWriter outboxWriter,
            ClockProvider clockProvider,
            ObjectMapper objectMapper,
            IngestionMetrics ingestionMetrics
    ) {
        this.organizationContextResolver = organizationContextResolver;
        this.properties = properties;
        this.metricRepository = metricRepository;
        this.usageEventStore = usageEventStore;
        this.batchRepository = batchRepository;
        this.lateArrivalClassifier = lateArrivalClassifier;
        this.outboxWriter = outboxWriter;
        this.clockProvider = clockProvider;
        this.objectMapper = objectMapper;
        this.ingestionMetrics = ingestionMetrics;
    }

    @Transactional
    public BatchIngestionResponse ingestBatch(
            String organizationHeader,
            BatchUsageIngestionRequest request
    ) {
        Timer.Sample batchSample = ingestionMetrics.startSample();
        var tenant = organizationContextResolver.resolveAndAuthorize(
                organizationHeader, OrganizationPermission.API_INTEGRATION_MANAGE);

        List<UsageEventItemRequest> items = request.events();
        if (items == null || items.isEmpty() || items.size() > properties.maxBatchSize()) {
            throw new MeteringException(
                    MeteringErrorCode.BATCH_SIZE_EXCEEDED,
                    "Batch size must be between 1 and " + properties.maxBatchSize() + " events."
            );
        }

        UUID batchId = UuidV7Generator.next();
        Instant ingestedAt = clockProvider.now();

        // Pass 1: Syntactic and field validation across all batch items without DB calls
        List<ParsedItem> parsedItems = new ArrayList<>(items.size());
        Set<String> normalizedMetricCodes = new HashSet<>();
        BatchIngestionResultItem[] resultSlots = new BatchIngestionResultItem[items.size()];

        for (int i = 0; i < items.size(); i++) {
            ParsedItem parsed = parseItem(i, items.get(i));
            parsedItems.add(parsed);
            if (parsed.validSyntax()) {
                normalizedMetricCodes.add(parsed.normalizedMetricCode());
            } else {
                resultSlots[i] = new BatchIngestionResultItem(
                        i,
                        parsed.safeIdempotencyKey(),
                        EventIngestionStatus.REJECTED,
                        null,
                        null,
                        null,
                        parsed.errorCode(),
                        parsed.errorMessage()
                );
            }
        }

        // Pass 2: Single batched metric lookup & semantic classification
        Map<String, MetricDefinition> metricsByCode = normalizedMetricCodes.isEmpty()
                ? Map.of()
                : loadMetricsMap(tenant.organizationId(), normalizedMetricCodes);

        Map<String, PreparedCandidate> firstSeenByKey = new LinkedHashMap<>();
        List<PreparedCandidate> insertCandidates = new ArrayList<>();
        List<PreparedCandidate> intraBatchDuplicates = new ArrayList<>();

        for (ParsedItem parsed : parsedItems) {
            if (!parsed.validSyntax()) {
                continue;
            }
            MetricDefinition metric = metricsByCode.get(parsed.normalizedMetricCode());
            if (metric == null) {
                resultSlots[parsed.index()] = rejectedItem(parsed.index(), parsed.idempotencyKey(),
                        MeteringErrorCode.METRIC_NOT_FOUND.code(),
                        "Metric '" + parsed.normalizedMetricCode() + "' not found in organization.");
                continue;
            }
            if (!metric.isActive()) {
                resultSlots[parsed.index()] = rejectedItem(parsed.index(), parsed.idempotencyKey(),
                        MeteringErrorCode.METRIC_ARCHIVED.code(),
                        "Metric '" + metric.getCode() + "' is archived.");
                continue;
            }

            String compatibilityError = validateMetricCompatibility(metric, parsed.properties());
            if (compatibilityError != null) {
                resultSlots[parsed.index()] = rejectedItem(parsed.index(), parsed.idempotencyKey(),
                        MeteringErrorCode.INVALID_EVENT_PROPERTY.code(), compatibilityError);
                continue;
            }

            LateArrivalClassifier.LateClassification lateClass;
            try {
                lateClass = lateArrivalClassifier.classify(
                        tenant.organizationId(), parsed.customerId(), parsed.eventTimestamp(), ingestedAt);
            } catch (MeteringException ex) {
                resultSlots[parsed.index()] = rejectedItem(parsed.index(), parsed.idempotencyKey(),
                        ex.getErrorCode().code(), ex.getMessage());
                continue;
            }

            String payloadHash = CanonicalEventHasher.computeHash(
                    tenant.organizationId(),
                    parsed.customerId(),
                    metric.getCode(),
                    parsed.quantity(),
                    parsed.eventTimestamp(),
                    parsed.properties()
            );

            PreparedCandidate candidate = new PreparedCandidate(
                    parsed.index(),
                    UuidV7Generator.next(),
                    tenant.organizationId(),
                    parsed.customerId(),
                    metric.getId(),
                    metric.getCode(),
                    batchId,
                    parsed.quantity(),
                    parsed.eventTimestamp(),
                    ingestedAt,
                    parsed.idempotencyKey(),
                    payloadHash,
                    serializeProperties(parsed.properties()),
                    lateClass.lateArrivalStatus(),
                    lateClass.processingStatus(),
                    lateClass.quarantined()
            );

            PreparedCandidate prior = firstSeenByKey.get(candidate.idempotencyKey());
            if (prior == null) {
                firstSeenByKey.put(candidate.idempotencyKey(), candidate);
                insertCandidates.add(candidate);
            } else if (prior.payloadHash().equals(candidate.payloadHash())) {
                intraBatchDuplicates.add(candidate);
            } else {
                resultSlots[candidate.index()] = conflictItem(candidate.index(), candidate.idempotencyKey());
            }
        }

        // Pass 3: Single PostgreSQL bulk UNNEST INSERT + conflict readback + outbox chunks
        long persistStart = System.nanoTime();
        Map<String, UUID> insertedByKey = Map.of();
        Map<String, JdbcUsageEventStore.ExistingEventSnapshot> existingByKey = Map.of();

        if (!insertCandidates.isEmpty()) {
            List<JdbcUsageEventStore.UsageEventInsertRow> insertRows = insertCandidates.stream()
                    .map(c -> new JdbcUsageEventStore.UsageEventInsertRow(
                            c.eventId(),
                            c.organizationId(),
                            c.customerId(),
                            c.metricId(),
                            c.metricCodeSnapshot(),
                            c.batchId(),
                            c.quantity(),
                            c.eventTimestamp(),
                            c.ingestedAt(),
                            c.idempotencyKey(),
                            c.payloadHash(),
                            c.propertiesJson(),
                            c.lateArrivalStatus(),
                            c.processingStatus(),
                            SCHEMA_VERSION,
                            c.ingestedAt()
                    ))
                    .toList();

            insertedByKey = usageEventStore.insertBatchReturningInsertedKeys(insertRows);

            if (insertedByKey.size() < insertCandidates.size()) {
                List<String> unresolvedKeys = new ArrayList<>();
                for (PreparedCandidate candidate : insertCandidates) {
                    if (!insertedByKey.containsKey(candidate.idempotencyKey())) {
                        unresolvedKeys.add(candidate.idempotencyKey());
                    }
                }
                existingByKey = usageEventStore.findExistingByKeys(tenant.organizationId(), unresolvedKeys);
            }
        }

        List<PreparedCandidate> acceptedForOutbox = new ArrayList<>();
        Map<LateArrivalStatus, Integer> acceptedByLate = new EnumMap<>(LateArrivalStatus.class);

        for (PreparedCandidate candidate : insertCandidates) {
            UUID insertedId = insertedByKey.get(candidate.idempotencyKey());
            if (insertedId != null) {
                resultSlots[candidate.index()] = new BatchIngestionResultItem(
                        candidate.index(),
                        candidate.idempotencyKey(),
                        EventIngestionStatus.ACCEPTED,
                        insertedId,
                        candidate.lateArrivalStatus(),
                        candidate.processingStatus(),
                        null,
                        null
                );
                acceptedByLate.merge(candidate.lateArrivalStatus(), 1, Integer::sum);
                if (!candidate.quarantined()) {
                    acceptedForOutbox.add(candidate);
                }
            } else {
                JdbcUsageEventStore.ExistingEventSnapshot snapshot = existingByKey.get(candidate.idempotencyKey());
                if (snapshot != null && snapshot.payloadHash().equals(candidate.payloadHash())) {
                    resultSlots[candidate.index()] = new BatchIngestionResultItem(
                            candidate.index(),
                            candidate.idempotencyKey(),
                            EventIngestionStatus.DUPLICATE,
                            snapshot.eventId(),
                            snapshot.lateArrivalStatus(),
                            snapshot.processingStatus(),
                            null,
                            "Duplicate event ignored idempotently."
                    );
                } else {
                    resultSlots[candidate.index()] = conflictItem(candidate.index(), candidate.idempotencyKey());
                }
            }
        }

        // Resolve intra-batch duplicates referencing whichever record won DB/prior evaluation
        for (PreparedCandidate dup : intraBatchDuplicates) {
            UUID winningId = insertedByKey.get(dup.idempotencyKey());
            if (winningId != null) {
                PreparedCandidate prior = firstSeenByKey.get(dup.idempotencyKey());
                resultSlots[dup.index()] = new BatchIngestionResultItem(
                        dup.index(),
                        dup.idempotencyKey(),
                        EventIngestionStatus.DUPLICATE,
                        winningId,
                        prior.lateArrivalStatus(),
                        prior.processingStatus(),
                        null,
                        "Duplicate event within same batch ignored idempotently."
                );
            } else {
                JdbcUsageEventStore.ExistingEventSnapshot snapshot = existingByKey.get(dup.idempotencyKey());
                if (snapshot != null && snapshot.payloadHash().equals(dup.payloadHash())) {
                    resultSlots[dup.index()] = new BatchIngestionResultItem(
                            dup.index(),
                            dup.idempotencyKey(),
                            EventIngestionStatus.DUPLICATE,
                            snapshot.eventId(),
                            snapshot.lateArrivalStatus(),
                            snapshot.processingStatus(),
                            null,
                            "Duplicate event ignored idempotently."
                    );
                } else {
                    resultSlots[dup.index()] = conflictItem(dup.index(), dup.idempotencyKey());
                }
            }
        }

        int accepted = 0;
        int duplicates = 0;
        int conflicts = 0;
        int rejected = 0;
        List<BatchIngestionResultItem> orderedResults = new ArrayList<>(items.size());
        for (BatchIngestionResultItem item : resultSlots) {
            orderedResults.add(item);
            switch (item.status()) {
                case ACCEPTED -> accepted++;
                case DUPLICATE -> duplicates++;
                case CONFLICT -> conflicts++;
                case REJECTED -> rejected++;
            }
        }

        BatchIngestionStatus batchStatus;
        if (conflicts == 0 && rejected == 0) {
            batchStatus = BatchIngestionStatus.ACCEPTED;
        } else if (accepted > 0 || duplicates > 0) {
            batchStatus = BatchIngestionStatus.PARTIALLY_ACCEPTED;
        } else {
            batchStatus = BatchIngestionStatus.REJECTED;
        }

        batchRepository.save(new UsageEventBatch(
                batchId,
                tenant.organizationId(),
                tenant.actorUserId(),
                items.size(),
                accepted,
                duplicates,
                conflicts,
                rejected,
                batchStatus,
                CorrelationContext.currentCorrelationId(),
                ingestedAt
        ));

        int outboxChunksEnqueued = enqueueOutboxChunks(batchId, tenant.organizationId(), ingestedAt, acceptedForOutbox);
        ingestionMetrics.recordPersistenceDuration(System.nanoTime() - persistStart);

        if (outboxChunksEnqueued > 0) {
            ingestionMetrics.addPendingOutboxDelta(outboxChunksEnqueued);
        }

        ingestionMetrics.recordBatchOutcome(
                batchSample,
                batchStatus,
                items.size(),
                duplicates,
                conflicts,
                rejected,
                acceptedByLate
        );

        log.info(
                "Processed usage batchId={} orgId={} received={} accepted={} duplicates={} conflicts={} rejected={} status={}",
                batchId, tenant.organizationId(), items.size(), accepted, duplicates, conflicts, rejected, batchStatus
        );

        return new BatchIngestionResponse(
                batchId,
                items.size(),
                accepted,
                duplicates,
                conflicts,
                rejected,
                batchStatus,
                orderedResults
        );
    }

    private int enqueueOutboxChunks(
            UUID batchId,
            UUID organizationId,
            Instant ingestedAt,
            List<PreparedCandidate> acceptedEvents
    ) {
        if (acceptedEvents.isEmpty()) {
            return 0;
        }
        int chunkSize = properties.outboxChunkSize();
        List<OutboxCommand> commands = new ArrayList<>((acceptedEvents.size() + chunkSize - 1) / chunkSize);

        for (int start = 0; start < acceptedEvents.size(); start += chunkSize) {
            int end = Math.min(start + chunkSize, acceptedEvents.size());
            List<Map<String, Object>> eventRefs = new ArrayList<>(end - start);
            for (int i = start; i < end; i++) {
                PreparedCandidate c = acceptedEvents.get(i);
                Map<String, Object> ref = new HashMap<>(8);
                ref.put("eventId", c.eventId().toString());
                ref.put("customerId", c.customerId().toString());
                ref.put("metricId", c.metricId().toString());
                ref.put("metricCode", c.metricCodeSnapshot());
                ref.put("quantity", c.quantity().toPlainString());
                ref.put("eventTimestamp", c.eventTimestamp().toString());
                ref.put("lateArrivalStatus", c.lateArrivalStatus().name());
                eventRefs.add(ref);
            }
            Map<String, Object> payload = new HashMap<>(4);
            payload.put("batchId", batchId.toString());
            payload.put("organizationId", organizationId.toString());
            payload.put("ingestedAt", ingestedAt.toString());
            payload.put("events", eventRefs);

            commands.add(new OutboxCommand(
                    OUTBOX_AGGREGATE_TYPE,
                    batchId,
                    OUTBOX_EVENT_TYPE,
                    payload
            ));
        }

        outboxWriter.enqueueAll(commands);
        return commands.size();
    }

    private Map<String, MetricDefinition> loadMetricsMap(UUID organizationId, Set<String> codes) {
        Map<String, MetricDefinition> map = new HashMap<>(codes.size() * 2);
        for (MetricDefinition def : metricRepository.findByOrganizationIdAndCodeIn(organizationId, codes)) {
            map.put(def.getCode(), def);
        }
        return map;
    }

    private ParsedItem parseItem(int index, UsageEventItemRequest raw) {
        if (raw == null) {
            return ParsedItem.invalid(index, null, MeteringErrorCode.INVALID_EVENT_PROPERTY.code(), "Event item must not be null.");
        }
        String safeKey = raw.idempotencyKey() != null ? raw.idempotencyKey().trim() : null;
        if (safeKey != null && safeKey.length() > 128) {
            safeKey = safeKey.substring(0, 128);
        }

        if (raw.idempotencyKey() == null || raw.idempotencyKey().isBlank()) {
            return ParsedItem.invalid(index, null, "VALIDATION_FAILED", "idempotencyKey is required.");
        }
        String trimmedKey = raw.idempotencyKey().trim();
        if (trimmedKey.length() > 128 || trimmedKey.chars().anyMatch(Character::isISOControl)) {
            return ParsedItem.invalid(index, safeKey, "VALIDATION_FAILED",
                    "idempotencyKey must be 1-128 printable characters.");
        }
        if (raw.customerId() == null) {
            return ParsedItem.invalid(index, trimmedKey, "VALIDATION_FAILED", "customerId is required.");
        }
        if (raw.timestamp() == null || raw.timestamp().isBlank()) {
            return ParsedItem.invalid(index, trimmedKey, MeteringErrorCode.EVENT_TIMESTAMP_OUT_OF_RANGE.code(),
                    "timestamp is required in ISO-8601 format with timezone.");
        }

        Instant parsedTimestamp;
        try {
            parsedTimestamp = OffsetDateTime.parse(raw.timestamp().trim()).toInstant().truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException ex) {
            return ParsedItem.invalid(index, trimmedKey, MeteringErrorCode.EVENT_TIMESTAMP_OUT_OF_RANGE.code(),
                    "timestamp must be a valid ISO-8601 timestamp including timezone offset or Z.");
        }

        try {
            String normalizedMetricCode = MetricCodeNormalizer.normalize(raw.metricCode());
            BigDecimal normalizedQuantity = PropertyValidator.validateQuantity(raw.quantity());
            Map<String, Object> canonicalProps = PropertyValidator.validateAndCanonicalizeProperties(
                    raw.properties(),
                    properties.maxPropertiesPerEvent(),
                    properties.maxPropertyKeyLength(),
                    properties.maxPropertyValueLength()
            );
            return ParsedItem.valid(index, raw.customerId(), normalizedMetricCode, normalizedQuantity,
                    parsedTimestamp, trimmedKey, canonicalProps);
        } catch (MeteringException ex) {
            return ParsedItem.invalid(index, trimmedKey, ex.getErrorCode().code(), ex.getMessage());
        }
    }

    private String validateMetricCompatibility(MetricDefinition metric, Map<String, Object> props) {
        String targetProp = metric.getEventProperty();
        if (targetProp == null || targetProp.isBlank()) {
            return null;
        }
        Object val = props.get(targetProp);
        if (val == null) {
            return "Event is missing required metric property '" + targetProp + "'.";
        }
        PropertyDataType expectedType = metric.getEventPropertyType();
        if (expectedType == null) {
            return null;
        }
        boolean matches = switch (expectedType) {
            case NUMBER -> val instanceof BigDecimal;
            case STRING -> val instanceof String;
            case BOOLEAN -> val instanceof Boolean;
        };
        if (!matches) {
            return "Metric property '" + targetProp + "' expects type " + expectedType + ".";
        }
        return null;
    }

    private String serializeProperties(Map<String, Object> propertiesMap) {
        try {
            return objectMapper.writeValueAsString(propertiesMap != null ? propertiesMap : Map.of());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize canonical event properties", ex);
        }
    }

    private BatchIngestionResultItem rejectedItem(int index, String idempotencyKey, String errorCode, String message) {
        return new BatchIngestionResultItem(
                index, idempotencyKey, EventIngestionStatus.REJECTED, null, null, null, errorCode, message);
    }

    private BatchIngestionResultItem conflictItem(int index, String idempotencyKey) {
        return new BatchIngestionResultItem(
                index,
                idempotencyKey,
                EventIngestionStatus.CONFLICT,
                null,
                null,
                null,
                MeteringErrorCode.IDEMPOTENCY_CONFLICT.code(),
                "Idempotency key has already been used with a different event payload."
        );
    }

    private record ParsedItem(
            int index,
            boolean validSyntax,
            UUID customerId,
            String normalizedMetricCode,
            BigDecimal quantity,
            Instant eventTimestamp,
            String idempotencyKey,
            String safeIdempotencyKey,
            Map<String, Object> properties,
            String errorCode,
            String errorMessage
    ) {
        static ParsedItem valid(
                int index,
                UUID customerId,
                String normalizedMetricCode,
                BigDecimal quantity,
                Instant eventTimestamp,
                String idempotencyKey,
                Map<String, Object> properties
        ) {
            return new ParsedItem(index, true, customerId, normalizedMetricCode, quantity, eventTimestamp,
                    idempotencyKey, idempotencyKey, properties, null, null);
        }

        static ParsedItem invalid(int index, String safeKey, String errorCode, String errorMessage) {
            return new ParsedItem(index, false, null, null, null, null, null, safeKey, Map.of(), errorCode, errorMessage);
        }
    }

    private record PreparedCandidate(
            int index,
            UUID eventId,
            UUID organizationId,
            UUID customerId,
            UUID metricId,
            String metricCodeSnapshot,
            UUID batchId,
            BigDecimal quantity,
            Instant eventTimestamp,
            Instant ingestedAt,
            String idempotencyKey,
            String payloadHash,
            String propertiesJson,
            LateArrivalStatus lateArrivalStatus,
            ProcessingStatus processingStatus,
            boolean quarantined
    ) {
    }
}
