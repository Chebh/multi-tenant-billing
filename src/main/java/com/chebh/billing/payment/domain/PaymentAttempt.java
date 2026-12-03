package com.chebh.billing.payment.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.util.MoneyUtils;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "payment_attempts")
@SQLRestriction("deleted = false")
public class PaymentAttempt extends BaseEntity {

	@Column(name = "invoice_id", nullable = false)
	private UUID invoiceId;

	@Convert(converter = PaymentStatusConverter.class)
	@Column(nullable = false, length = 32)
	private PaymentStatus status;

	@Column(name = "amount_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal amountMinor;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Column(name = "attempted_at", nullable = false)
	private OffsetDateTime attemptedAt;

	@Column(name = "failure_reason", length = 500)
	private String failureReason;

	protected PaymentAttempt() {
	}

	public PaymentAttempt(UUID invoiceId, BigDecimal amountMinor, String currency, PaymentStatus status,
			String failureReason) {
		this.invoiceId = invoiceId;
		this.amountMinor = MoneyUtils.minorUnits(amountMinor);
		this.currency = currency;
		this.status = status;
		this.failureReason = failureReason;
		this.attemptedAt = OffsetDateTime.now(ZoneOffset.UTC);
	}

	public UUID getInvoiceId() {
		return invoiceId;
	}

	public PaymentStatus getStatus() {
		return status;
	}

	public BigDecimal getAmountMinor() {
		return amountMinor;
	}

	public String getCurrency() {
		return currency;
	}

	public OffsetDateTime getAttemptedAt() {
		return attemptedAt;
	}

	public String getFailureReason() {
		return failureReason;
	}
}
