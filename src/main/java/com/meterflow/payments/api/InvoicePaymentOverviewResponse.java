package com.meterflow.payments.api;

import java.util.List;

public record InvoicePaymentOverviewResponse(
        InvoicePaymentSummaryResponse summary,
        List<PaymentResponse> payments,
        DunningRecordResponse activeDunning
) {
}
