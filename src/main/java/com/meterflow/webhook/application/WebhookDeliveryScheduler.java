package com.meterflow.webhook.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(
        name = "meterflow.webhook.delivery.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class WebhookDeliveryScheduler {

    private final WebhookDeliveryService deliveryService;

    public WebhookDeliveryScheduler(WebhookDeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @Scheduled(fixedDelayString = "${meterflow.webhook.delivery.scheduler-fixed-delay-ms:2000}")
    public void dispatchDueWebhooks() {
        deliveryService.dispatchDueDeliveriesGlobally();
    }
}
