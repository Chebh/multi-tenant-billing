package com.chebh.billing.payment.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.domain.InvoiceType;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;
import com.chebh.billing.payment.web.dto.PaymentAttemptResponse;
import com.chebh.billing.payment.repository.PaymentAttemptRepository;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class PaymentServiceTest {

	private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
	private final PaymentAttemptRepository attemptRepository = mock(PaymentAttemptRepository.class);
	private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
	private final PaymentSimulator simulator = new PaymentSimulator();
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private final PaymentService service = new PaymentService(
			invoiceRepository, attemptRepository, subscriptionRepository, simulator,
			webhookEventPublisher, idempotencyService, auditLogService, meterRegistry);

	@Test
	void successfulPaymentPaysInvoiceAndActivatesSubscription() {
		UUID invoiceId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		Invoice invoice = openInvoice(subscriptionId);
		Subscription subscription = subscription(SubscriptionStatus.PAST_DUE);
		when(invoiceRepository.findById(invoiceId)).thenReturn(Optional.of(invoice));
		when(attemptRepository.saveAndFlush(any(PaymentAttempt.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		when(subscriptionRepository.findById(subscriptionId)).thenReturn(Optional.of(subscription));

		PaymentAttempt attempt = service.simulatePayment(invoiceId, true);

		assertEquals(PaymentStatus.SUCCEEDED, attempt.getStatus());
		assertEquals(InvoiceStatus.PAID, invoice.getStatus());
		assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
		assertEquals(1.0, meterRegistry.counter("billing.payment", "result", "success").count());
		verify(attemptRepository).saveAndFlush(any(PaymentAttempt.class));
	}

	@Test
	void failedPaymentMarksInvoiceAndSubscriptionPastDue() {
		UUID invoiceId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		Invoice invoice = openInvoice(subscriptionId);
		Subscription subscription = subscription(SubscriptionStatus.ACTIVE);
		when(invoiceRepository.findById(invoiceId)).thenReturn(Optional.of(invoice));
		when(attemptRepository.saveAndFlush(any(PaymentAttempt.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		when(subscriptionRepository.findById(subscriptionId)).thenReturn(Optional.of(subscription));

		PaymentAttempt attempt = service.simulatePayment(invoiceId, false);

		assertEquals(PaymentStatus.FAILED, attempt.getStatus());
		assertEquals(InvoiceStatus.PAST_DUE, invoice.getStatus());
		assertEquals(SubscriptionStatus.PAST_DUE, subscription.getStatus());
		assertEquals(1.0, meterRegistry.counter("billing.payment", "result", "failure").count());
	}

	@Test
	void rejectsPaymentForPaidInvoice() {
		UUID invoiceId = UUID.randomUUID();
		Invoice invoice = openInvoice(null);
		invoice.markPaid(OffsetDateTime.now(ZoneOffset.UTC));
		when(invoiceRepository.findById(invoiceId)).thenReturn(Optional.of(invoice));

		org.junit.jupiter.api.Assertions.assertThrows(
				ConflictException.class, () -> service.simulatePayment(invoiceId, true));
	}

	@Test
	void replaysTheOriginalPaymentForRepeatedIdempotencyKey() {
		UUID invoiceId = UUID.randomUUID();
		UUID attemptId = UUID.randomUUID();
		PaymentAttemptResponse existingAttempt = new PaymentAttemptResponse(
				attemptId, invoiceId, PaymentStatus.SUCCEEDED, BigDecimal.valueOf(1000), "USD", null, null);
		var reservation = new IdempotencyService.Reservation(attemptId, null, "snapshot");
		when(idempotencyService.normalizeKey("once")).thenReturn("once");
		when(idempotencyService.reserveOrLoad("once", "payment_attempt", invoiceId + ":true"))
				.thenReturn(Optional.of(reservation));
		when(idempotencyService.originalResponse(reservation, PaymentAttemptResponse.class)).thenReturn(existingAttempt);

		PaymentAttemptResponse result = service.simulatePayment(invoiceId, true, "once");

		assertEquals(existingAttempt, result);
		verify(invoiceRepository, never()).findById(invoiceId);
	}

	private Invoice openInvoice(UUID subscriptionId) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Invoice invoice = new Invoice(subscriptionId, "INV-TEST", InvoiceType.SUBSCRIPTION,
				"USD", BigDecimal.valueOf(1000), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(1000), now, now.plusDays(30));
		invoice.finalizeInvoice(now);
		return invoice;
	}

	private Subscription subscription(SubscriptionStatus status) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		return new Subscription(status, now, now.plusDays(30), null, BigDecimal.ZERO);
	}
}
