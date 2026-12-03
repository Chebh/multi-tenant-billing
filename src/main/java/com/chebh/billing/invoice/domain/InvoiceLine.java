package com.chebh.billing.invoice.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "invoice_lines")
@SQLRestriction("deleted = false")
public class InvoiceLine extends BaseEntity {

	@Column(name = "invoice_id", nullable = false)
	private UUID invoiceId;

	@Column(nullable = false, columnDefinition = "text")
	private String description;

	@Column(nullable = false)
	private int quantity;

	@Column(name = "amount_minor", nullable = false)
	private long amountMinor;

	@Column(name = "period_start")
	private OffsetDateTime periodStart;

	@Column(name = "period_end")
	private OffsetDateTime periodEnd;

	protected InvoiceLine() {
	}

	public InvoiceLine(UUID invoiceId, String description, int quantity, long amountMinor,
			OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		this.invoiceId = invoiceId;
		this.description = description;
		this.quantity = quantity;
		this.amountMinor = amountMinor;
		this.periodStart = periodStart;
		this.periodEnd = periodEnd;
	}

	public UUID getInvoiceId() {
		return invoiceId;
	}

	public String getDescription() {
		return description;
	}

	public int getQuantity() {
		return quantity;
	}

	public long getAmountMinor() {
		return amountMinor;
	}

	public OffsetDateTime getPeriodStart() {
		return periodStart;
	}

	public OffsetDateTime getPeriodEnd() {
		return periodEnd;
	}
}
