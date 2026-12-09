package com.meterflow.credits.api;

import java.util.List;

public record InvoiceCreditsResponse(
        InvoiceCreditSummaryResponse summary,
        List<CreditApplicationResponse> creditApplications,
        List<CreditNoteResponse> creditNotes
) {
}
