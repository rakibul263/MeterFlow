package com.meterflow.credits.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Profile-configurable bounded scheduler triggering {@link CreditExpirationService} passes.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.credits.expiration-scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CreditExpirationScheduler {

    private final CreditExpirationService expirationService;

    public CreditExpirationScheduler(CreditExpirationService expirationService) {
        this.expirationService = expirationService;
    }

    @Scheduled(fixedDelayString = "${meterflow.credits.expiration-fixed-delay-ms:5000}")
    public void runDueCreditExpirations() {
        expirationService.processDueExpirations();
    }
}
