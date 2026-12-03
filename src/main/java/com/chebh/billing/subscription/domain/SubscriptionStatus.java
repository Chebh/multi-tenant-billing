package com.chebh.billing.subscription.domain;

public enum SubscriptionStatus {
	TRIALING,
	ACTIVE,
	PAST_DUE,
	CANCELED,
	UNPAID,
	INCOMPLETE,
	PAUSED
}
