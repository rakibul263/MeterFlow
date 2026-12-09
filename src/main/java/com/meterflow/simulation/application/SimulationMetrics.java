package com.meterflow.simulation.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

@Component
public class SimulationMetrics {

    private final Counter simulationsCreated;
    private final Counter simulationsCompleted;
    private final Counter simulationsFailed;
    private final Timer simulationDuration;

    public SimulationMetrics(MeterRegistry meterRegistry) {
        this.simulationsCreated = Counter.builder("meterflow.pricing.simulations.created")
                .description("Total pricing simulations initiated")
                .register(meterRegistry);
        this.simulationsCompleted = Counter.builder("meterflow.pricing.simulations.completed")
                .description("Total pricing simulations completed successfully")
                .register(meterRegistry);
        this.simulationsFailed = Counter.builder("meterflow.pricing.simulations.failed")
                .description("Total pricing simulations failing validation or execution")
                .register(meterRegistry);
        this.simulationDuration = Timer.builder("meterflow.pricing.simulations.duration")
                .description("Duration of dry-run historical pricing simulations")
                .register(meterRegistry);
    }

    public Timer.Sample startSample() { return Timer.start(); }

    public void stopDurationTimer(Timer.Sample sample) {
        if (sample != null) sample.stop(simulationDuration);
    }

    public void recordCreated() { simulationsCreated.increment(); }
    public void recordCompleted() { simulationsCompleted.increment(); }
    public void recordFailed() { simulationsFailed.increment(); }
}
