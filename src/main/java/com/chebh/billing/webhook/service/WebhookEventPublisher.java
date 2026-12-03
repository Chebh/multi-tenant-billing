package com.chebh.billing.webhook.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.webhook.domain.WebhookDelivery;
import com.chebh.billing.webhook.domain.WebhookEndpoint;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.repository.WebhookDeliveryRepository;
import com.chebh.billing.webhook.repository.WebhookEndpointRepository;

@Service
public class WebhookEventPublisher {

	private final WebhookEndpointRepository endpointRepository;
	private final WebhookDeliveryRepository deliveryRepository;

	public WebhookEventPublisher(WebhookEndpointRepository endpointRepository,
			WebhookDeliveryRepository deliveryRepository) {
		this.endpointRepository = endpointRepository;
		this.deliveryRepository = deliveryRepository;
	}

	@Transactional
	public void enqueue(WebhookEventType eventType, String jsonPayload) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (WebhookEndpoint endpoint : endpointRepository.findAllByEnabledTrueOrderByCreatedAtAsc()) {
			if (endpoint.subscribesTo(eventType)) {
				deliveryRepository.save(new WebhookDelivery(endpoint.getId(), eventType.eventName(),
						jsonPayload, now));
			}
		}
	}
}
