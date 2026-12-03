package com.chebh.billing.webhook.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "webhook_deliveries")
@SQLRestriction("deleted = false")
public class WebhookDelivery extends BaseEntity {

	@Column(name = "endpoint_id", nullable = false)
	private UUID endpointId;

	@Column(name = "source_event_id")
	private UUID sourceEventId;

	@Column(name = "event_type", nullable = false, length = 100)
	private String eventType;

	@Column(nullable = false, columnDefinition = "text")
	private String payload;

	@Convert(converter = DeliveryStatusConverter.class)
	@Column(nullable = false, length = 32)
	private DeliveryStatus status;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "next_attempt_at")
	private OffsetDateTime nextAttemptAt;

	@Column(name = "response_status")
	private Integer responseStatus;

	@Column(name = "response_body", columnDefinition = "text")
	private String responseBody;

	@Column(name = "last_attempt_at")
	private OffsetDateTime lastAttemptAt;

	@Column(name = "last_error", columnDefinition = "text")
	private String lastError;

	protected WebhookDelivery() {
	}

	public WebhookDelivery(UUID endpointId, String eventType, String payload, OffsetDateTime nextAttemptAt) {
		this.endpointId = endpointId;
		this.eventType = eventType;
		this.payload = payload;
		this.status = DeliveryStatus.PENDING;
		this.nextAttemptAt = nextAttemptAt;
	}

	public WebhookDelivery(UUID endpointId, UUID sourceEventId, String eventType, String payload,
			OffsetDateTime nextAttemptAt) {
		this(endpointId, eventType, payload, nextAttemptAt);
		this.sourceEventId = sourceEventId;
	}

	public UUID getEndpointId() {
		return endpointId;
	}

	public UUID getSourceEventId() {
		return sourceEventId;
	}

	public String getEventType() {
		return eventType;
	}

	public String getPayload() {
		return payload;
	}

	public DeliveryStatus getStatus() {
		return status;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	public OffsetDateTime getNextAttemptAt() {
		return nextAttemptAt;
	}

	public Integer getResponseStatus() {
		return responseStatus;
	}

	public String getResponseBody() {
		return responseBody;
	}

	public OffsetDateTime getLastAttemptAt() {
		return lastAttemptAt;
	}

	public String getLastError() {
		return lastError;
	}

	public void beginAttempt(OffsetDateTime at) {
		if (status != DeliveryStatus.PENDING) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only pending webhook deliveries can be sent");
		}
		attemptCount++;
		lastAttemptAt = at;
		nextAttemptAt = null;
	}

	public void markSucceeded(int httpStatus, String body) {
		status = DeliveryStatus.SUCCEEDED;
		responseStatus = httpStatus;
		responseBody = body;
		lastError = null;
		nextAttemptAt = null;
	}

	public void markFailed(Integer httpStatus, String body, String error, OffsetDateTime retryAt,
			int maxAttempts) {
		responseStatus = httpStatus;
		responseBody = body;
		lastError = error;
		if (attemptCount >= maxAttempts) {
			status = DeliveryStatus.FAILED;
			nextAttemptAt = null;
		} else {
			status = DeliveryStatus.PENDING;
			nextAttemptAt = retryAt;
		}
	}

	public void requestManualRetry(OffsetDateTime now) {
		if (status != DeliveryStatus.FAILED) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only failed deliveries can be retried manually");
		}
		status = DeliveryStatus.PENDING;
		attemptCount = 0;
		nextAttemptAt = now;
		lastError = null;
	}
}
