package com.chebh.billing.subscription.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;

public record SubscriptionResponse(
		UUID id,
		UUID planId,
		int quantity,
		SubscriptionStatus status,
		OffsetDateTime currentPeriodStart,
		OffsetDateTime currentPeriodEnd,
		OffsetDateTime trialEndsAt,
		boolean cancelAtPeriodEnd,
		UUID invoiceId) {

	public static SubscriptionResponse from(Subscription subscription, SubscriptionItem item, UUID invoiceId) {
		return new SubscriptionResponse(subscription.getId(), item.getPlanId(), item.getQuantity(),
				subscription.getStatus(), subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(),
				subscription.getTrialEndsAt(), subscription.isCancelAtPeriodEnd(), invoiceId);
	}
}
