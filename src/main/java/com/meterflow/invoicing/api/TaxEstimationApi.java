package com.meterflow.invoicing.api;

import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Public read-only tax estimation contract exported by {@code invoicing::api} so downstream
 * live-spend estimators reuse Phase 7 tax rules and rounding without duplication.
 */
public interface TaxEstimationApi {

    TaxEstimateResponse estimateTax(
            UUID organizationId,
            Instant referenceTimestamp,
            CurrencyCode currency,
            List<TaxableLineInput> lines
    );
}
