package com.meterflow.metering.api;

import com.meterflow.metering.application.BatchIngestionService;
import com.meterflow.metering.application.MeterFlowIngestionProperties;
import com.meterflow.metering.application.UsageQueryService;
import com.meterflow.metering.domain.MeteringErrorCode;
import com.meterflow.metering.domain.MeteringException;
import com.meterflow.shared.api.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * REST endpoints for high-throughput batch usage event ingestion and tenant audit inspection.
 */
@RestController
@Validated
@Tag(name = "Usage Ingestion", description = "Idempotent batch usage event ingestion and traceability")
@SecurityRequirement(name = "BearerAuth")
public class UsageIngestionController {

    private final BatchIngestionService batchIngestionService;
    private final UsageQueryService usageQueryService;
    private final MeterFlowIngestionProperties ingestionProperties;

    public UsageIngestionController(
            BatchIngestionService batchIngestionService,
            UsageQueryService usageQueryService,
            MeterFlowIngestionProperties ingestionProperties
    ) {
        this.batchIngestionService = batchIngestionService;
        this.usageQueryService = usageQueryService;
        this.ingestionProperties = ingestionProperties;
    }

    @PostMapping(
            value = {"/api/v1/usage/events/batch", "/api/v1/usage-events/batch"},
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @Operation(summary = "Ingest up to 1,000 raw usage events atomically with idempotency guarantees")
    public ResponseEntity<BatchIngestionResponse> ingestBatch(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @Valid @RequestBody BatchUsageIngestionRequest request,
            HttpServletRequest httpRequest
    ) {
        long contentLength = httpRequest.getContentLengthLong();
        if (contentLength > ingestionProperties.maxPayloadBytes()) {
            throw new MeteringException(
                    MeteringErrorCode.PAYLOAD_TOO_LARGE,
                    "Ingestion batch exceeds maximum permitted payload size of "
                            + ingestionProperties.maxPayloadBytes() + " bytes."
            );
        }
        BatchIngestionResponse response = batchIngestionService.ingestBatch(organizationIdHeader, request);
        HttpStatus httpStatus = response.status() == BatchIngestionStatus.ACCEPTED
                ? HttpStatus.ACCEPTED
                : HttpStatus.valueOf(207);
        return ResponseEntity.status(httpStatus).body(response);
    }

    @GetMapping("/api/v1/usage/events")
    @Operation(summary = "List raw persisted usage events for the authorized organization")
    public ResponseEntity<PagedResponse<UsageEventSummaryResponse>> listUsageEvents(
            @RequestHeader(value = "X-Organization-Id", required = false) String organizationIdHeader,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(usageQueryService.listEvents(organizationIdHeader, customerId, page, size));
    }
}
