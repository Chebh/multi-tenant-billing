package com.chebh.billing.webhook.web.dto;

import java.util.UUID;

public record WebhookCreatedResponse(UUID id, String url, String signingSecret) {
}
