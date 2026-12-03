package com.chebh.billing.webhook.domain;

import java.util.Arrays;

public enum WebhookEventType {
	SUBSCRIPTION_CREATED("subscription.created"),
	SUBSCRIPTION_UPDATED("subscription.updated"),
	SUBSCRIPTION_CANCELED("subscription.canceled"),
	INVOICE_CREATED("invoice.created"),
	INVOICE_PAID("invoice.paid"),
	INVOICE_PAYMENT_FAILED("invoice.payment_failed"),
	SUBSCRIPTION_TRIAL_WILL_END("customer.subscription.trial_will_end"),
	DUNNING_STARTED("dunning.started"),
	DUNNING_COMPLETED("dunning.completed");

	private final String eventName;

	WebhookEventType(String eventName) {
		this.eventName = eventName;
	}

	public String eventName() {
		return eventName;
	}

	public static WebhookEventType fromEventName(String eventName) {
		return Arrays.stream(values())
				.filter(type -> type.eventName.equals(eventName))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException("Unknown webhook event type: " + eventName));
	}
}
