package com.chebh.billing.webhook.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.webhook.service.WebhookService;
import com.chebh.billing.webhook.service.WebhookDeliveryService;
import com.chebh.billing.webhook.web.dto.WebhookCreateRequest;
import com.chebh.billing.webhook.web.dto.WebhookCreatedResponse;
import com.chebh.billing.webhook.web.dto.WebhookDeliveryResponse;
import com.chebh.billing.webhook.web.dto.WebhookResponse;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/webhooks")
public class WebhookController {

	private final WebhookService webhookService;
	private final WebhookDeliveryService deliveryService;

	public WebhookController(WebhookService webhookService, WebhookDeliveryService deliveryService) {
		this.webhookService = webhookService;
		this.deliveryService = deliveryService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public WebhookCreatedResponse create(@Valid @RequestBody WebhookCreateRequest request) {
		var registration = webhookService.create(request.url(), request.events(),
				request.maxAttempts() == null ? 8 : request.maxAttempts());
		return new WebhookCreatedResponse(registration.endpoint().getId(),
				registration.endpoint().getUrl(), registration.signingSecret());
	}

	@GetMapping
	public List<WebhookResponse> list() {
		return webhookService.list().stream().map(WebhookResponse::from).toList();
	}

	@GetMapping("/deliveries")
	public List<WebhookDeliveryResponse> deliveries() {
		return deliveryService.list().stream().map(WebhookDeliveryResponse::from).toList();
	}

	@PostMapping("/{id}/disable")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void disable(@PathVariable UUID id) {
		webhookService.disable(id);
	}

	@PostMapping("/deliveries/{deliveryId}/retry")
	@ResponseStatus(HttpStatus.ACCEPTED)
	public void retry(@PathVariable UUID deliveryId) {
		deliveryService.retry(deliveryId);
	}
}
