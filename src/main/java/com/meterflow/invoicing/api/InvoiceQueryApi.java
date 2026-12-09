package com.meterflow.invoicing.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public read facade exported by {@code invoicing::api} for downstream credits, payments, live spend, and reporting modules.
 */
public interface InvoiceQueryApi {

    Optional<InvoiceResponse> findInvoice(UUID organizationId, UUID invoiceId);

    Optional<InvoiceTraceResponse> findInvoiceTrace(UUID organizationId, UUID invoiceId);

    List<InvoiceResponse> findCustomerInvoices(UUID organizationId, UUID customerId);

    Optional<InvoiceResponse> findFinalizedInvoiceForPeriod(UUID organizationId, UUID subscriptionPeriodId);

    List<InvoiceResponse> findFinalizedInvoicesForCustomerInWindow(
            UUID organizationId,
            UUID customerId,
            Instant windowStart,
            Instant windowEnd
    );
}
