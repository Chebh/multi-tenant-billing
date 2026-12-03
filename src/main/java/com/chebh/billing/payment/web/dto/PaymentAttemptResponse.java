package com.chebh.billing.payment.web.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;

public record PaymentAttemptResponse(UUID id, UUID invoiceId, PaymentStatus status, BigDecimal amountMinor,
		String currency, OffsetDateTime attemptedAt, String failureReason) {

	public static PaymentAttemptResponse from(PaymentAttempt attempt) {
		return new PaymentAttemptResponse(attempt.getId(), attempt.getInvoiceId(), attempt.getStatus(),
				attempt.getAmountMinor(), attempt.getCurrency(), attempt.getAttemptedAt(),
				attempt.getFailureReason());
	}
}
