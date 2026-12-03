package com.chebh.billing.subscription.web.dto;

import com.chebh.billing.subscription.domain.CancellationReason;

import jakarta.validation.constraints.NotNull;

public record CancelSubscriptionRequest(boolean atPeriodEnd, @NotNull CancellationReason reason) {
}
