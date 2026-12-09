package com.meterflow.webhook.api;

import java.util.List;

public record WebhookDeliveryDetailResponse(
        WebhookDeliveryResponse delivery,
        String endpointUrl,
        String apiVersion,
        String rawPayload,
        List<WebhookDeliveryAttemptResponse> attempts,
        List<WebhookReplayRecordResponse> replays
) {
}
