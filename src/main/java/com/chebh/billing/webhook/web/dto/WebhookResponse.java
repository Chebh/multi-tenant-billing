package com.chebh.billing.webhook.web.dto;

import java.util.Set;
import java.util.UUID;

import com.chebh.billing.webhook.domain.WebhookEndpoint;

public record WebhookResponse(UUID id, String url, boolean enabled, Set<String> events) {

	public static WebhookResponse from(WebhookEndpoint endpoint) {
		return new WebhookResponse(endpoint.getId(), endpoint.getUrl(), endpoint.isEnabled(),
				endpoint.getSubscribedEvents());
	}
}
