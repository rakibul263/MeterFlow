package com.meterflow.webhook.application;

import com.meterflow.invoicing.api.InvoiceFinalizedEvent;
import com.meterflow.livespend.api.BudgetThresholdReachedEvent;
import com.meterflow.payments.api.PaymentFailedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Spring Modulith listeners capturing required billing events cleanly after source commit
 * and persisting durable webhook deliveries without executing outbound HTTP I/O inline.
 */
@Component
public class WebhookEventListeners {

    private final WebhookEventIngestionService ingestionService;

    public WebhookEventListeners(WebhookEventIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @ApplicationModuleListener
    public void onInvoiceFinalized(InvoiceFinalizedEvent event) {
        ingestionService.ingestInvoiceFinalised(event);
    }

    @ApplicationModuleListener
    public void onPaymentFailed(PaymentFailedEvent event) {
        ingestionService.ingestPaymentFailed(event);
    }

    @ApplicationModuleListener
    public void onBudgetThresholdReached(BudgetThresholdReachedEvent event) {
        ingestionService.ingestUsageThresholdReached(event);
    }
}
