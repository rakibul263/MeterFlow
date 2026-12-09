package com.meterflow.credits.api;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public read contract exported by {@code credits::api} for downstream Phase 9-12 modules
 * (Payments payable resolution, Reporting, Live Spend).
 */
public interface CreditQueryApi {

    List<CreditAccountResponse> findCustomerCreditAccounts(UUID organizationId, UUID customerId);

    Optional<InvoiceCreditSummaryResponse> findInvoiceCreditSummary(UUID organizationId, UUID invoiceId);

    Optional<CreditNoteResponse> findCreditNote(UUID organizationId, UUID creditNoteId);

    Optional<BigDecimal> getRemainingInvoicePayable(UUID organizationId, UUID invoiceId);
}
