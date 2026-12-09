package com.meterflow.payments.application;

import com.meterflow.payments.api.PaymentProviderOutcome;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "meterflow.payments")
public record MeterFlowPaymentProperties(
        @DefaultValue("true") boolean autoCollectOnFinalization,
        @DefaultValue("true") boolean allowPartialPayments,
        @DefaultValue("MOCK_PROVIDER") String defaultProvider,
        @DefaultValue("P30D") Duration idempotencyTtl,
        DunningConfig dunning,
        MockConfig mock
) {
    public record DunningConfig(
            @DefaultValue({"1", "3", "7"}) List<Integer> retryOffsetDays,
            @DefaultValue("true") boolean schedulerEnabled,
            @DefaultValue("5000") long schedulerFixedDelayMs,
            @DefaultValue("50") int schedulerBatchSize
    ) {
    }

    public record MockConfig(
            @DefaultValue("SUCCEEDED") PaymentProviderOutcome defaultOutcome,
            @DefaultValue("false") boolean simulationEndpointEnabled
    ) {
    }
}
