package com.meterflow.livespend.api;

import java.util.List;
import java.util.UUID;

/**
 * Public read facade exported by {@code livespend::api} for downstream modules (Phase 12 Reporting / Portal).
 */
public interface LiveSpendQueryApi {

    LiveSpendEstimateResponse getCurrentSpend(UUID organizationId, UUID customerId, UUID subscriptionId);

    List<BudgetResponse> findCustomerActiveBudgets(UUID organizationId, UUID customerId);
}
