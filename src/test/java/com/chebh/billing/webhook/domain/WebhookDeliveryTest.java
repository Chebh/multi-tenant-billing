package com.chebh.billing.webhook.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class WebhookDeliveryTest {

	@Test
	void retainsPendingStatusWhileRetriesRemain() {
		OffsetDateTime now = OffsetDateTime.now();
		WebhookDelivery delivery = new WebhookDelivery(
				UUID.randomUUID(), "invoice.created", "{}", now);
		delivery.beginAttempt(now);

		delivery.markFailed(503, "unavailable", "HTTP 503", now.plusSeconds(30), 3);

		assertEquals(DeliveryStatus.PENDING, delivery.getStatus());
		assertEquals(1, delivery.getAttemptCount());
		assertEquals(now.plusSeconds(30), delivery.getNextAttemptAt());
	}

	@Test
	void marksDeliveryFailedAfterRetryLimitIsReached() {
		OffsetDateTime now = OffsetDateTime.now();
		WebhookDelivery delivery = new WebhookDelivery(
				UUID.randomUUID(), "invoice.created", "{}", now);
		delivery.beginAttempt(now);
		delivery.beginAttempt(now.plusSeconds(30));

		delivery.markFailed(503, "unavailable", "HTTP 503", now.plusMinutes(2), 2);

		assertEquals(DeliveryStatus.FAILED, delivery.getStatus());
		assertNull(delivery.getNextAttemptAt());
	}

	@Test
	void manualRetryResetsAttemptLimitAndMakesDeliveryImmediatelyDue() {
		OffsetDateTime now = OffsetDateTime.now();
		WebhookDelivery delivery = new WebhookDelivery(
				UUID.randomUUID(), "invoice.created", "{}", now);
		delivery.beginAttempt(now);
		delivery.markFailed(500, "error", "HTTP 500", null, 1);

		delivery.requestManualRetry(now.plusMinutes(1));

		assertEquals(DeliveryStatus.PENDING, delivery.getStatus());
		assertEquals(0, delivery.getAttemptCount());
		assertEquals(now.plusMinutes(1), delivery.getNextAttemptAt());
	}
}
