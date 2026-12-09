package com.meterflow.payments.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Public read boundary exported by {@code payments::api} for downstream Reporting, Webhook, and Notification modules.
 */
public interface PaymentQueryApi {

    Optional<PaymentResponse> findPayment(UUID organizationId, UUID paymentId);

    Optional<InvoicePaymentSummaryResponse> findInvoicePaymentSummary(UUID organizationId, UUID invoiceId);

    CustomerPaymentAccountResponse getCustomerPaymentAccount(UUID organizationId, UUID customerId);
}
