package com.meterflow.webhook.domain;

import com.meterflow.webhook.api.WebhookDeliveryStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Explicit lifecycle transition guard preventing illegal webhook delivery state mutations.
 */
@Component
public class WebhookDeliveryStateMachine {

    private static final Map<WebhookDeliveryStatus, Set<WebhookDeliveryStatus>> ALLOWED_TRANSITIONS;

    static {
        EnumMap<WebhookDeliveryStatus, Set<WebhookDeliveryStatus>> map =
                new EnumMap<>(WebhookDeliveryStatus.class);
        map.put(WebhookDeliveryStatus.PENDING, EnumSet.of(
                WebhookDeliveryStatus.PROCESSING,
                WebhookDeliveryStatus.CANCELLED
        ));
        map.put(WebhookDeliveryStatus.PROCESSING, EnumSet.of(
                WebhookDeliveryStatus.SUCCEEDED,
                WebhookDeliveryStatus.RETRY_SCHEDULED,
                WebhookDeliveryStatus.FAILED_PERMANENTLY,
                WebhookDeliveryStatus.CANCELLED
        ));
        map.put(WebhookDeliveryStatus.RETRY_SCHEDULED, EnumSet.of(
                WebhookDeliveryStatus.PROCESSING,
                WebhookDeliveryStatus.CANCELLED
        ));
        map.put(WebhookDeliveryStatus.SUCCEEDED, EnumSet.of(
                WebhookDeliveryStatus.PROCESSING
        ));
        map.put(WebhookDeliveryStatus.FAILED_PERMANENTLY, EnumSet.of(
                WebhookDeliveryStatus.PROCESSING
        ));
        map.put(WebhookDeliveryStatus.CANCELLED, EnumSet.of(
                WebhookDeliveryStatus.PROCESSING
        ));
        ALLOWED_TRANSITIONS = Map.copyOf(map);
    }

    public boolean isTransitionAllowed(WebhookDeliveryStatus from, WebhookDeliveryStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, EnumSet.noneOf(WebhookDeliveryStatus.class)).contains(to);
    }

    public void assertTransitionAllowed(WebhookDeliveryStatus from, WebhookDeliveryStatus to) {
        if (!isTransitionAllowed(from, to)) {
            throw new WebhookException(
                    WebhookErrorCode.INVALID_STATE_TRANSITION,
                    "Illegal webhook delivery state transition from " + from + " to " + to + "."
            );
        }
    }
}
