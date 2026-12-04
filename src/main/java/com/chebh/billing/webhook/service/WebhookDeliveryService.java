package com.chebh.billing.webhook.service;

import java.net.URI;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.observability.BillingAlertService;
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
	private final WebhookSecretCipher secretCipher;
	private final CloseableHttpClient httpClient;
	private final BillingAlertService billingAlertService;

	public WebhookDeliveryService(WebhookDeliveryRepository deliveryRepository,
			WebhookEndpointRepository endpointRepository, WebhookSigner signer,
			WebhookUrlValidator urlValidator, WebhookSecretCipher secretCipher,
			CloseableHttpClient httpClient, BillingAlertService billingAlertService) {
		this.deliveryRepository = deliveryRepository;
		this.endpointRepository = endpointRepository;
		this.signer = signer;
		this.urlValidator = urlValidator;
		this.secretCipher = secretCipher;
		this.httpClient = httpClient;
		this.billingAlertService = billingAlertService;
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
				recordDeliveryResult("failure");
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
			HttpPost request = new HttpPost(target);
			request.setHeader("Content-Type", "application/json");
			request.setHeader("X-Billing-Event", delivery.getEventType());
			request.setHeader("X-Billing-Signature", signer.signature(
					secretCipher.decrypt(endpoint.getSigningSecret()), timestamp, delivery.getPayload()));
			request.setEntity(new StringEntity(delivery.getPayload(), ContentType.APPLICATION_JSON));
			DeliveryResponse response = httpClient.execute(request, httpResponse -> {
				String body = "";
				if (httpResponse.getEntity() != null) {
					try (InputStream responseBody = httpResponse.getEntity().getContent()) {
						body = new String(responseBody.readNBytes(RESPONSE_BODY_LIMIT), StandardCharsets.UTF_8);
					}
				}
				return new DeliveryResponse(httpResponse.getCode(), body);
			});
			if (response.statusCode() >= 200 && response.statusCode() < 300) {
				delivery.markSucceeded(response.statusCode(), response.body());
				recordDeliveryResult("success");
			} else {
				markFailed(delivery, endpoint, now, response.statusCode(), response.body(),
						"Endpoint returned HTTP " + response.statusCode());
			}
		} catch (IOException exception) {
			markFailed(delivery, endpoint, now, null, null, exception.getMessage());
		} catch (BusinessException exception) {
			markFailed(delivery, endpoint, now, null, null, exception.getMessage());
		}
	}

	private record DeliveryResponse(int statusCode, String body) {
	}

	private void markFailed(WebhookDelivery delivery, WebhookEndpoint endpoint, OffsetDateTime now,
			Integer status, String body, String error) {
		long delaySeconds = Math.min(3600L, 30L << Math.min(delivery.getAttemptCount() - 1, 7));
		delivery.markFailed(status, body, error,
				now.plusSeconds(delaySeconds), endpoint.getMaxAttempts());
		recordDeliveryResult("failure");
	}

	private void recordDeliveryResult(String result) {
		billingAlertService.recordWebhookDeliveryResult(result);
	}
}
