package com.chebh.billing.webhook.web.dto;

import java.util.Set;

import com.chebh.billing.webhook.domain.WebhookEventType;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;

public record WebhookCreateRequest(
		@NotBlank String url,
		@NotEmpty Set<WebhookEventType> events,
		@Min(1) @Max(20) Integer maxAttempts) {
}
