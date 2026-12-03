package com.chebh.billing.webhook.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.webhook.domain.OutboxEvent;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.repository.OutboxEventRepository;

@Service
public class WebhookEventPublisher {

	private final OutboxEventRepository eventRepository;

	public WebhookEventPublisher(OutboxEventRepository eventRepository) {
		this.eventRepository = eventRepository;
	}

	@Transactional
	public void enqueue(WebhookEventType eventType, String jsonPayload) {
		eventRepository.save(new OutboxEvent(eventType.eventName(), jsonPayload));
	}
}
