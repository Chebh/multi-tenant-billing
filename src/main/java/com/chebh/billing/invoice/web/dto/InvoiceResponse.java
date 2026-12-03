package com.chebh.billing.invoice.web.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.domain.InvoiceType;

public record InvoiceResponse(
		UUID id,
		UUID subscriptionId,
		String invoiceNumber,
		InvoiceStatus status,
		InvoiceType type,
		String currency,
		BigDecimal subtotalMinor,
		BigDecimal taxMinor,
		BigDecimal taxPercentage,
		BigDecimal totalMinor,
		OffsetDateTime issuedAt,
		OffsetDateTime dueAt,
		OffsetDateTime finalizedAt,
		OffsetDateTime paidAt,
		List<InvoiceLineResponse> lines) {

	public static InvoiceResponse from(Invoice invoice, List<InvoiceLineResponse> lines) {
		return new InvoiceResponse(invoice.getId(), invoice.getSubscriptionId(), invoice.getInvoiceNumber(),
				invoice.getStatus(), invoice.getInvoiceType(), invoice.getCurrency(),
				invoice.getSubtotalMinor(), invoice.getTaxMinor(), invoice.getTaxPercentage(),
				invoice.getTotalMinor(), invoice.getIssuedAt(), invoice.getDueAt(),
				invoice.getFinalizedAt(), invoice.getPaidAt(), List.copyOf(lines));
	}
}
