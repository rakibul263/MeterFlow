package com.meterflow.catalogue.application;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Typed configuration governing published plan version Redis caching and preview flags.
 */
@Validated
@ConfigurationProperties(prefix = "meterflow.pricing")
public record MeterFlowPricingProperties(
        boolean cacheEnabled,
        @NotNull
        Duration cacheTtl,
        boolean allowDraftPreviewCalculation
) {
}
