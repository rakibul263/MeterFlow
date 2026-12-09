package com.meterflow.catalogue.domain;

import com.meterflow.catalogue.api.BillingCycle;
import com.meterflow.catalogue.api.MinimumCommitmentSpec;
import com.meterflow.catalogue.api.PricingPlanVersionStatus;
import com.meterflow.shared.domain.CurrencyCode;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable domain snapshot of a pricing plan version ready for validation or calculation.
 */
public record PricingPlanVersionModel(
        UUID id,
        UUID pricingPlanId,
        UUID organizationId,
        String planCode,
        String planName,
        int versionNumber,
        PricingPlanVersionStatus status,
        BillingCycle billingCycle,
        CurrencyCode currency,
        Instant effectiveFrom,
        Instant publishedAt,
        Instant archivedAt,
        MinimumCommitmentSpec planMinimumCommitment,
        List<PricingComponentModel> components
) {
    public PricingPlanVersionModel {
        Objects.requireNonNull(id, "version id is required");
        Objects.requireNonNull(pricingPlanId, "pricingPlanId is required");
        Objects.requireNonNull(organizationId, "organizationId is required");
        Objects.requireNonNull(status, "status is required");
        Objects.requireNonNull(billingCycle, "billingCycle is required");
        Objects.requireNonNull(currency, "currency is required");
        components = components == null ? List.of() : List.copyOf(components);
    }

    public void assertModifiable() {
        if (status != PricingPlanVersionStatus.DRAFT) {
            throw new CatalogueException(
                    CatalogueErrorCode.PLAN_VERSION_IMMUTABLE,
                    "Pricing plan version " + versionNumber + " in status " + status + " is immutable."
            );
        }
    }

    public void assertCalculable(boolean allowDraftPreview) {
        if (status == PricingPlanVersionStatus.ARCHIVED) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_STATE_TRANSITION,
                    "Archived pricing plan version " + versionNumber + " cannot be used for new calculations."
            );
        }
        if (!allowDraftPreview && status != PricingPlanVersionStatus.PUBLISHED) {
            throw new CatalogueException(
                    CatalogueErrorCode.INVALID_STATE_TRANSITION,
                    "Pricing plan version " + versionNumber + " must be PUBLISHED before calculation."
            );
        }
    }
}
