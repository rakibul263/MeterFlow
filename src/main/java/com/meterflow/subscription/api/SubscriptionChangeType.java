package com.meterflow.subscription.api;

/**
 * Classification of plan or seat change requests on an active subscription.
 */
public enum SubscriptionChangeType {
    PLAN_UPGRADE,
    PLAN_DOWNGRADE,
    SEAT_CHANGE,
    MIGRATION
}
