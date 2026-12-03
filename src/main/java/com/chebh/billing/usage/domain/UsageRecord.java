package com.chebh.billing.usage.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "usage_records")
@SQLRestriction("deleted = false")
public class UsageRecord extends BaseEntity {

	@Column(name = "subscription_id", nullable = false)
	private UUID subscriptionId;

	@Column(nullable = false)
	private int quantity;

	@Column(name = "occurred_at", nullable = false)
	private OffsetDateTime occurredAt;

	@Column(name = "invoice_id")
	private UUID invoiceId;

	@Column(name = "idempotency_key", nullable = false, length = 255)
	private String idempotencyKey;

	protected UsageRecord() {
	}

	public UsageRecord(UUID subscriptionId, int quantity, OffsetDateTime occurredAt, String idempotencyKey) {
		this.subscriptionId = subscriptionId;
		this.quantity = quantity;
		this.occurredAt = occurredAt;
		this.idempotencyKey = idempotencyKey;
	}

	public UUID getSubscriptionId() {
		return subscriptionId;
	}

	public int getQuantity() {
		return quantity;
	}

	public OffsetDateTime getOccurredAt() {
		return occurredAt;
	}

	public UUID getInvoiceId() {
		return invoiceId;
	}

	public void assignToInvoice(UUID invoiceId) {
		if (this.invoiceId != null) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Usage record has already been invoiced");
		}
		this.invoiceId = invoiceId;
	}
}
