package com.chebh.billing.usage.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.usage.domain.UsageRecord;

public record UsageRecordResponse(UUID id, UUID subscriptionId, int quantity,
		OffsetDateTime occurredAt, UUID invoiceId) {

	public static UsageRecordResponse from(UsageRecord record) {
		return new UsageRecordResponse(record.getId(), record.getSubscriptionId(),
				record.getQuantity(), record.getOccurredAt(), record.getInvoiceId());
	}
}
