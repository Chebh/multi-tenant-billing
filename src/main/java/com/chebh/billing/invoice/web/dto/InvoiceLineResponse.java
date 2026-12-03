package com.chebh.billing.invoice.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.invoice.domain.InvoiceLine;

public record InvoiceLineResponse(UUID id, String description, int quantity, long amountMinor,
		OffsetDateTime periodStart, OffsetDateTime periodEnd) {

	public static InvoiceLineResponse from(InvoiceLine line) {
		return new InvoiceLineResponse(line.getId(), line.getDescription(), line.getQuantity(),
				line.getAmountMinor(), line.getPeriodStart(), line.getPeriodEnd());
	}
}
