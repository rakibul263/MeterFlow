package com.meterflow.reporting.api;

import com.meterflow.credits.api.CreditAccountResponse;
import com.meterflow.invoicing.api.InvoiceResponse;
import com.meterflow.livespend.api.BudgetResponse;
import com.meterflow.livespend.api.LiveSpendEstimateResponse;
import com.meterflow.payments.api.CustomerPaymentAccountResponse;
import com.meterflow.shared.domain.CurrencyCode;
import com.meterflow.subscription.api.SubscriptionResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only self-service Customer Portal overview aggregated from existing module APIs.
 */
public record CustomerPortalOverviewResponse(
        UUID organizationId,
        UUID customerId,
        LiveSpendEstimateResponse liveSpendEstimate,
        List<SubscriptionResponse> activeSubscriptions,
        List<BudgetResponse> activeBudgets,
        List<AdminOverviewResponse.RecentThresholdAlertItem> recentAlerts,
        List<InvoiceResponse> recentInvoices,
        Map<CurrencyCode, BigDecimal> outstandingAmountByCurrency,
        CustomerPaymentAccountResponse paymentAccount,
        List<CreditAccountResponse> creditAccounts,
        List<UsageSeriesPointResponse> recentUsage,
        long unreadNotificationsCount,
        Instant generatedAt
) {
}
