package com.meterflow.notification.api;

import com.meterflow.shared.api.PagedResponse;

import java.util.UUID;

public interface NotificationQueryApi {

    PagedResponse<NotificationResponse> listOrganizationNotifications(UUID organizationId, UUID customerId, int page, int size);

    long countUnreadNotifications(UUID organizationId, UUID customerId);
}
