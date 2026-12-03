package com.chebh.billing.webhook.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.webhook.domain.DeliveryStatus;
import com.chebh.billing.webhook.domain.WebhookDelivery;

public record WebhookDeliveryResponse(UUID id, UUID endpointId, String eventType,
		DeliveryStatus status, int attemptCount, Integer responseStatus, String responseBody,
		String lastError, OffsetDateTime lastAttemptAt, OffsetDateTime nextAttemptAt) {

	public static WebhookDeliveryResponse from(WebhookDelivery delivery) {
		return new WebhookDeliveryResponse(delivery.getId(), delivery.getEndpointId(),
				delivery.getEventType(), delivery.getStatus(), delivery.getAttemptCount(),
				delivery.getResponseStatus(), delivery.getResponseBody(), delivery.getLastError(),
				delivery.getLastAttemptAt(), delivery.getNextAttemptAt());
	}
}
