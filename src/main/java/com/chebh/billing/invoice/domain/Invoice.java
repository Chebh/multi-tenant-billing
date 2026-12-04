package com.chebh.billing.invoice.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.util.MoneyUtils;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "invoices")
@SQLRestriction("deleted = false")
public class Invoice extends BaseEntity {

	@Column(name = "subscription_id")
	private UUID subscriptionId;

	@Column(name = "invoice_number", nullable = false, length = 100)
	private String invoiceNumber;

	@Convert(converter = InvoiceStatusConverter.class)
	@Column(nullable = false, length = 32)
	private InvoiceStatus status;

	@Convert(converter = InvoiceTypeConverter.class)
	@Column(name = "invoice_type", nullable = false, length = 32)
	private InvoiceType invoiceType;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Column(name = "subtotal_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal subtotalMinor;

	@Column(name = "tax_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal taxMinor;

	@Column(name = "tax_percentage", nullable = false, precision = 5, scale = 2)
	private BigDecimal taxPercentage;

	@Column(name = "total_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal totalMinor;

	@Column(name = "issued_at")
	private OffsetDateTime issuedAt;

	@Column(name = "due_at")
	private OffsetDateTime dueAt;

	@Column(name = "finalized_at")
	private OffsetDateTime finalizedAt;

	@Column(name = "paid_at")
	private OffsetDateTime paidAt;

	@Column(name = "voided_at")
	private OffsetDateTime voidedAt;

	protected Invoice() {
	}

	public Invoice(UUID subscriptionId, String invoiceNumber, InvoiceType invoiceType, String currency,
			BigDecimal subtotalMinor, BigDecimal taxMinor, BigDecimal taxPercentage, BigDecimal totalMinor,
			OffsetDateTime issuedAt, OffsetDateTime dueAt) {
		this.subscriptionId = subscriptionId;
		this.invoiceNumber = invoiceNumber;
		this.status = InvoiceStatus.DRAFT;
		this.invoiceType = invoiceType;
		this.currency = currency;
		this.subtotalMinor = MoneyUtils.minorUnits(subtotalMinor);
		this.taxMinor = MoneyUtils.minorUnits(taxMinor);
		this.taxPercentage = taxPercentage;
		this.totalMinor = MoneyUtils.minorUnits(totalMinor);
		this.issuedAt = issuedAt;
		this.dueAt = dueAt;
	}

	public UUID getSubscriptionId() {
		return subscriptionId;
	}

	public String getInvoiceNumber() {
		return invoiceNumber;
	}

	public InvoiceStatus getStatus() {
		return status;
	}

	public InvoiceType getInvoiceType() {
		return invoiceType;
	}

	public String getCurrency() {
		return currency;
	}

	public BigDecimal getSubtotalMinor() {
		return subtotalMinor;
	}

	public BigDecimal getTaxMinor() {
		return taxMinor;
	}

	public BigDecimal getTaxPercentage() {
		return taxPercentage;
	}

	public BigDecimal getTotalMinor() {
		return totalMinor;
	}

	public OffsetDateTime getIssuedAt() {
		return issuedAt;
	}

	public OffsetDateTime getDueAt() {
		return dueAt;
	}

	public OffsetDateTime getFinalizedAt() {
		return finalizedAt;
	}

	public OffsetDateTime getPaidAt() {
		return paidAt;
	}

	public OffsetDateTime getVoidedAt() {
		return voidedAt;
	}

	public void finalizeInvoice(OffsetDateTime at) {
		if (status != InvoiceStatus.DRAFT) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only draft invoices can be finalized");
		}
		status = InvoiceStatus.OPEN;
		finalizedAt = at;
	}

	public void markPaid(OffsetDateTime at) {
		if (status != InvoiceStatus.OPEN && status != InvoiceStatus.PAST_DUE) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only open invoices can be marked paid");
		}
		status = InvoiceStatus.PAID;
		paidAt = at;
	}

	public void markVoid(OffsetDateTime at) {
		if (status != InvoiceStatus.DRAFT && status != InvoiceStatus.OPEN) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only draft or open invoices can be voided");
		}
		status = InvoiceStatus.VOID;
		voidedAt = at;
	}

	public void markPastDue() {
		if (status == InvoiceStatus.OPEN) {
			status = InvoiceStatus.PAST_DUE;
		}
	}

	public void writeOff() {
		if (status != InvoiceStatus.PAST_DUE) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only past-due invoices can be written off");
		}
		status = InvoiceStatus.UNCOLLECTIBLE;
	}
}
