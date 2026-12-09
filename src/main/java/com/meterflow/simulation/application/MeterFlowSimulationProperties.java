package com.meterflow.simulation.application;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "meterflow.simulation")
public record MeterFlowSimulationProperties(
        @NotBlank @DefaultValue("v1") String engineVersion,
        @DefaultValue("false") boolean allowDraftAlternativeVersions,
        @Min(1) @Max(100) @DefaultValue("100") int maxHistoryPageSize
) {
}
