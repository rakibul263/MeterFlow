package com.meterflow.credits.api;

import jakarta.validation.constraints.Size;

import java.util.UUID;

public record ReviewDisputeRequest(
        UUID assignedReviewerUserId,
        @Size(max = 120, message = "reviewerIdentity must not exceed 120 characters")
        String reviewerIdentity,
        @Size(max = 1500, message = "notes must not exceed 1500 characters")
        String notes
) {
}
