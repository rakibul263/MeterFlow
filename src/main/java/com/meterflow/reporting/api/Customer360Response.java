package com.meterflow.reporting.api;

import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.subscription.api.SubscriptionResponse;

import java.util.List;
import java.util.UUID;

/**
 * Composite read-only Customer 360 projection combining subscriptions, invoices, payment standing,
 * prepaid credit balances, budgets, usage summary, and current live spend estimate.
 */
public record Customer360Response(
        UUID organizationId,
        UUID customerId,
        CustomerPaymentAccountResponse paymentAccount,
        List<SubscriptionResponse> subscriptions,
        List<InvoiceResponse> recentInvoices,
        List<AdminOverviewResponse.RecentPaymentFailureItem> recentPaymentFailures,
        List<CreditAccountResponse> creditAccounts,
        List<BudgetResponse> activeBudgets,
        List<UsageSeriesPointResponse> recentUsage,
        LiveSpendEstimateResponse liveSpendEstimate
) {
}
