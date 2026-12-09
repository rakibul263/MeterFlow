package com.meterflow.payments.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Profile-configurable bounded scheduler triggering {@link DunningService#runDueRetriesGlobally()}.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.payments.dunning.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class DunningRetryScheduler {

    private final DunningService dunningService;

    public DunningRetryScheduler(DunningService dunningService) {
        this.dunningService = dunningService;
    }

    @Scheduled(fixedDelayString = "${meterflow.payments.dunning.scheduler-fixed-delay-ms:5000}")
    public void runDueDunningRetries() {
        dunningService.runDueRetriesGlobally();
    }
}
