package com.meterflow.shared.logging;

import io.micrometer.context.ContextSnapshot;
import io.micrometer.context.ContextSnapshotFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

import java.util.Map;

/**
 * Propagates Micrometer trace context and SLF4J MDC (including correlationId) across async execution boundaries.
 */
@Configuration
public class ObservabilityConfig {

    @Bean
    public TaskDecorator contextPropagatingTaskDecorator() {
        ContextSnapshotFactory snapshotFactory = ContextSnapshotFactory.builder().build();
        return runnable -> {
            ContextSnapshot snapshot = snapshotFactory.captureAll();
            Map<String, String> callerMdc = MDC.getCopyOfContextMap();
            return () -> {
                Map<String, String> previousMdc = MDC.getCopyOfContextMap();
                if (callerMdc != null) {
                    MDC.setContextMap(callerMdc);
                } else {
                    MDC.clear();
                }
                try (ContextSnapshot.Scope ignored = snapshot.setThreadLocals()) {
                    runnable.run();
                } finally {
                    if (previousMdc != null) {
                        MDC.setContextMap(previousMdc);
                    } else {
                        MDC.clear();
                    }
                }
            };
        };
    }
}
