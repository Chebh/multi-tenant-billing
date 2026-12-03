package com.chebh.billing.webhook.domain;

import java.time.OffsetDateTime;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "outbox_events")
@SQLRestriction("deleted = false")
public class OutboxEvent extends BaseEntity {

	@Column(name = "event_type", nullable = false, length = 100)
	private String eventType;

	@Column(nullable = false, columnDefinition = "text")
	private String payload;

	@Column(name = "dispatched_at")
	private OffsetDateTime dispatchedAt;

	protected OutboxEvent() {
	}

	public OutboxEvent(String eventType, String payload) {
		this.eventType = eventType;
		this.payload = payload;
	}

	public String getEventType() {
		return eventType;
	}

	public String getPayload() {
		return payload;
	}

	public OffsetDateTime getDispatchedAt() {
		return dispatchedAt;
	}

	public void markDispatched(OffsetDateTime at) {
		if (dispatchedAt == null) {
			dispatchedAt = at;
		}
	}
}
