package com.meterflow.metering.application;

import com.meterflow.metering.api.BillingPeriodBoundaryProvider;
import com.meterflow.metering.api.LateArrivalStatus;
import com.meterflow.metering.api.ProcessingStatus;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Classifies incoming usage event timestamps relative to ingestion time and the 72-hour FR1 grace window
 * without modifying original event timestamps or assuming arbitrary calendar boundaries.
 */
@Service
public class LateArrivalClassifier {

    private final MeterFlowIngestionProperties properties;
    private final BillingPeriodBoundaryProvider boundaryProvider;

    public LateArrivalClassifier(
            MeterFlowIngestionProperties properties,
            BillingPeriodBoundaryProvider boundaryProvider
    ) {
        this.properties = properties;
        this.boundaryProvider = boundaryProvider;
    }

    public LateClassification classify(
            UUID organizationId,
            UUID customerId,
            Instant eventTimestamp,
            Instant ingestedAt
    ) {
        if (eventTimestamp.isAfter(ingestedAt.plus(properties.maxFutureSkew()))) {
            throw new MeteringException(
                    MeteringErrorCode.EVENT_TIMESTAMP_OUT_OF_RANGE,
                    "Event timestamp exceeds maximum permitted future skew."
            );
        }
        if (eventTimestamp.isBefore(ingestedAt.minus(properties.maxEventAge()))) {
            throw new MeteringException(
                    MeteringErrorCode.EVENT_TIMESTAMP_OUT_OF_RANGE,
                    "Event timestamp is older than maximum supported ingestion retention window."
            );
        }

        Optional<Instant> closedAtOpt = boundaryProvider.findClosedPeriodBoundary(
                organizationId,
                customerId,
                eventTimestamp
        );
        if (closedAtOpt.isEmpty()) {
            return new LateClassification(
                    LateArrivalStatus.PENDING_PERIOD_RESOLUTION,
                    ProcessingStatus.PENDING,
                    false
            );
        }

        Instant periodCloseAt = closedAtOpt.get();
        if (!ingestedAt.isAfter(periodCloseAt)) {
            return new LateClassification(LateArrivalStatus.ON_TIME, ProcessingStatus.PENDING, false);
        }

        Duration lateBy = Duration.between(periodCloseAt, ingestedAt);
        if (!lateBy.minus(properties.lateGraceWindow()).isPositive()) {
            return new LateClassification(LateArrivalStatus.LATE_WITHIN_GRACE, ProcessingStatus.PENDING, false);
        }

        // Beyond 72-hour grace window: quarantined in usage_events (EXPIRED_BEYOND_GRACE) without outbox emission
        return new LateClassification(
                LateArrivalStatus.BEYOND_GRACE_WINDOW,
                ProcessingStatus.EXPIRED_BEYOND_GRACE,
                true
        );
    }

    public record LateClassification(
            LateArrivalStatus lateArrivalStatus,
            ProcessingStatus processingStatus,
            boolean quarantined
    ) {
    }
}

