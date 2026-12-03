package com.chebh.billing.webhook.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.webhook.domain.OutboxEvent;
import com.chebh.billing.webhook.domain.WebhookDelivery;
import com.chebh.billing.webhook.domain.WebhookEndpoint;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.repository.OutboxEventRepository;
import com.chebh.billing.webhook.repository.WebhookDeliveryRepository;
import com.chebh.billing.webhook.repository.WebhookEndpointRepository;

@Service
public class OutboxDispatcher {

	private final OutboxEventRepository eventRepository;
	private final WebhookEndpointRepository endpointRepository;
	private final WebhookDeliveryRepository deliveryRepository;

	public OutboxDispatcher(OutboxEventRepository eventRepository,
			WebhookEndpointRepository endpointRepository,
			WebhookDeliveryRepository deliveryRepository) {
		this.eventRepository = eventRepository;
		this.endpointRepository = endpointRepository;
		this.deliveryRepository = deliveryRepository;
	}

	@Transactional
	public int dispatchPending() {
		TenantContext.requireTenantId();
		List<OutboxEvent> events = eventRepository.findTop100ByDispatchedAtIsNullOrderByCreatedAtAsc();
		List<WebhookEndpoint> endpoints = endpointRepository.findAllByEnabledTrueOrderByCreatedAtAsc();
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);

		for (OutboxEvent event : events) {
			for (WebhookEndpoint endpoint : endpoints) {
				if (endpoint.subscribesTo(WebhookEventType.fromEventName(event.getEventType()))) {
					deliveryRepository.save(new WebhookDelivery(endpoint.getId(), event.getId(),
							event.getEventType(), event.getPayload(), now));
				}
			}
			event.markDispatched(now);
		}
		return events.size();
	}
}
