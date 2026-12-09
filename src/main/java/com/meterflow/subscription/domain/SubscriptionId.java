package com.meterflow.subscription.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Immutable strongly-typed value object identifying a subscription.
 */
public record SubscriptionId(UUID value) {

    public SubscriptionId {
        Objects.requireNonNull(value, "subscriptionId must not be null");
    }

    public static SubscriptionId of(UUID value) {
        return new SubscriptionId(value);
    }
}
