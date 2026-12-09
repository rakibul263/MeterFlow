package com.meterflow.catalogue.application;

import com.meterflow.shared.domain.CurrencyCode;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Bounded-cardinality Micrometer metrics tracking pricing calculations, failures,
 * duration latency, strategy executions, invalid configuration rejections, and plan publications.
 */
@Component
public class PricingMetrics {

    private final MeterRegistry registry;
    private final Counter calculationsCompleted;
    private final Counter calculationsFailed;
    private final Counter invalidConfigurations;
    private final Counter versionsPublished;
    private final Timer calculationDuration;

    public PricingMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.calculationsCompleted = Counter.builder("meterflow.pricing.calculations.completed")
                .description("Count of completed pricing calculations")
                .register(registry);
        this.calculationsFailed = Counter.builder("meterflow.pricing.calculations.failed")
                .description("Count of failed pricing calculations")
                .register(registry);
        this.invalidConfigurations = Counter.builder("meterflow.pricing.configurations.invalid")
                .description("Count of invalid pricing configurations rejected")
                .register(registry);
        this.versionsPublished = Counter.builder("meterflow.pricing.plans.published")
                .description("Count of pricing plan versions published")
                .register(registry);
        this.calculationDuration = Timer.builder("meterflow.pricing.calculation.duration")
                .description("Latency of pricing plan evaluation and trace persistence")
                .register(registry);
    }

    public Timer.Sample startSample() {
        return Timer.start(registry);
    }

    public void stopCalculationTimer(Timer.Sample sample) {
        sample.stop(calculationDuration);
    }

    public void recordCalculationCompleted(CurrencyCode currency) {
        calculationsCompleted.increment();
        Counter.builder("meterflow.pricing.calculations.by_currency")
                .tag("currency", currency.name())
                .description("Completed pricing calculations partitioned by currency")
                .register(registry)
                .increment();
    }

    public void recordCalculationFailed(String reasonCode) {
        calculationsFailed.increment();
        Counter.builder("meterflow.pricing.calculations.errors")
                .tag("error_code", reasonCode != null ? reasonCode : "UNKNOWN")
                .description("Failed pricing calculations by error code")
                .register(registry)
                .increment();
    }

    public void recordStrategyExecution(String chargeType) {
        String safeTag = chargeType == null || chargeType.isBlank()
                ? "UNKNOWN"
                : chargeType.trim().toUpperCase(Locale.ROOT);
        Counter.builder("meterflow.pricing.strategy.executions")
                .tag("charge_type", safeTag)
                .description("Count of component pricing calculations executed per charge strategy")
                .register(registry)
                .increment();
    }

    public void recordInvalidConfiguration() {
        invalidConfigurations.increment();
    }

    public void recordVersionPublished() {
        versionsPublished.increment();
    }
}
