package com.chebh.billing.webhook.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.webhook.domain.DeliveryStatus;
import com.chebh.billing.webhook.domain.WebhookDelivery;
import com.chebh.billing.webhook.domain.WebhookEndpoint;
import com.chebh.billing.webhook.repository.WebhookDeliveryRepository;
import com.chebh.billing.webhook.repository.WebhookEndpointRepository;

@Service
public class WebhookDeliveryService {

	private static final int RESPONSE_BODY_LIMIT = 8192;
	private final WebhookDeliveryRepository deliveryRepository;
	private final WebhookEndpointRepository endpointRepository;
	private final WebhookSigner signer;
	private final WebhookUrlValidator urlValidator;
	private final HttpClient httpClient = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(5))
			.followRedirects(HttpClient.Redirect.NEVER)
			.build();

	public WebhookDeliveryService(WebhookDeliveryRepository deliveryRepository,
			WebhookEndpointRepository endpointRepository, WebhookSigner signer,
			WebhookUrlValidator urlValidator) {
		this.deliveryRepository = deliveryRepository;
		this.endpointRepository = endpointRepository;
		this.signer = signer;
		this.urlValidator = urlValidator;
	}

	@Transactional
	public int dispatchDue() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		List<WebhookDelivery> due = deliveryRepository
				.findAllByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAtAsc(
						DeliveryStatus.PENDING, now);
		for (WebhookDelivery delivery : due) {
			WebhookEndpoint endpoint = endpointRepository.findById(delivery.getEndpointId())
					.orElseThrow(() -> new ResourceNotFoundException(
							ErrorCode.WEBHOOK_NOT_FOUND, "Webhook endpoint not found"));
			if (!endpoint.isEnabled()) {
				delivery.markFailed(410, null, "Endpoint is disabled", null, delivery.getAttemptCount());
				continue;
			}
			deliver(delivery, endpoint, now);
		}
		return due.size();
	}

	@Transactional(readOnly = true)
	public List<WebhookDelivery> list() {
		return deliveryRepository.findAllByOrderByCreatedAtDesc();
	}

	@Transactional
	public void retry(UUID deliveryId) {
		WebhookDelivery delivery = deliveryRepository.findById(deliveryId)
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.WEBHOOK_NOT_FOUND, "Webhook delivery not found"));
		delivery.requestManualRetry(OffsetDateTime.now(ZoneOffset.UTC));
	}

	private void deliver(WebhookDelivery delivery, WebhookEndpoint endpoint, OffsetDateTime now) {
		delivery.beginAttempt(now);
		try {
			long timestamp = now.toEpochSecond();
			URI target = urlValidator.validate(endpoint.getUrl());
			HttpRequest request = HttpRequest.newBuilder(target)
					.timeout(Duration.ofSeconds(15))
					.header("Content-Type", "application/json")
					.header("X-Billing-Event", delivery.getEventType())
					.header("X-Billing-Signature", signer.signature(
							endpoint.getSigningSecret(), timestamp, delivery.getPayload()))
					.POST(HttpRequest.BodyPublishers.ofString(delivery.getPayload()))
					.build();
			HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
			String body;
			try (InputStream responseBody = response.body()) {
				body = new String(responseBody.readNBytes(RESPONSE_BODY_LIMIT), StandardCharsets.UTF_8);
			}
			if (response.statusCode() >= 200 && response.statusCode() < 300) {
				delivery.markSucceeded(response.statusCode(), body);
			} else {
				markFailed(delivery, endpoint, now, response.statusCode(), body,
						"Endpoint returned HTTP " + response.statusCode());
			}
		} catch (IOException exception) {
			markFailed(delivery, endpoint, now, null, null, exception.getMessage());
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			markFailed(delivery, endpoint, now, null, null, "Delivery interrupted");
		}
	}

	private void markFailed(WebhookDelivery delivery, WebhookEndpoint endpoint, OffsetDateTime now,
			Integer status, String body, String error) {
		long delaySeconds = Math.min(3600L, 30L << Math.min(delivery.getAttemptCount() - 1, 7));
		delivery.markFailed(status, body, error,
				now.plusSeconds(delaySeconds), endpoint.getMaxAttempts());
	}
}
