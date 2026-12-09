package com.meterflow.metering.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Scheduled dispatcher triggering transactional usage outbox polling when enabled.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "meterflow.ingestion.outbox-relay-enabled", havingValue = "true", matchIfMissing = true)
public class UsageOutboxScheduler {

    private final UsageOutboxRelay outboxRelay;

    public UsageOutboxScheduler(UsageOutboxRelay outboxRelay) {
        this.outboxRelay = outboxRelay;
    }

    @Scheduled(fixedDelayString = "${meterflow.ingestion.outbox-relay-fixed-delay-ms:500}")
    public void runRelay() {
        outboxRelay.pollAndDispatchOnce();
    }
}

