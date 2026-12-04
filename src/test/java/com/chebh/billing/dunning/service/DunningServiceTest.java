package com.chebh.billing.dunning.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.domain.InvoiceType;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;
import com.chebh.billing.payment.repository.PaymentAttemptRepository;
import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class DunningServiceTest {

	private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
	private final PaymentAttemptRepository attemptRepository = mock(PaymentAttemptRepository.class);
	private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
	private final PaymentService paymentService = mock(PaymentService.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private final DunningService service = new DunningService(
			invoiceRepository, attemptRepository, subscriptionRepository, paymentService, webhookEventPublisher,
			meterRegistry);

	@Test
	void recordsAgesForOpenInvoices() {
		OffsetDateTime issuedAt = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		Invoice invoice = new Invoice(null, "INV-OPEN", InvoiceType.SUBSCRIPTION,
				"USD", BigDecimal.valueOf(1000), BigDecimal.ZERO, BigDecimal.ZERO,
				BigDecimal.valueOf(1000), issuedAt, issuedAt.plusDays(30));
		invoice.finalizeInvoice(issuedAt);
		when(invoiceRepository.findAllByStatus(InvoiceStatus.OPEN)).thenReturn(List.of(invoice));

		assertEquals(0, service.processDueRetries(issuedAt.plusHours(12)));

		assertEquals(1, meterRegistry.timer("billing.invoice.open.age").count());
		assertEquals(43200.0, meterRegistry.timer("billing.invoice.open.age")
				.totalTime(java.util.concurrent.TimeUnit.SECONDS));
	}

	@Test
	void retriesOnceTheConfiguredDayIsReached() {
		OffsetDateTime firstAttempt = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		Invoice invoice = pastDueInvoice(UUID.randomUUID(), UUID.randomUUID(), firstAttempt);
		when(invoiceRepository.findAllByStatus(InvoiceStatus.PAST_DUE)).thenReturn(List.of(invoice));
		when(attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoice.getId()))
				.thenReturn(List.of(attempt(invoice.getId(), firstAttempt)));
		when(paymentService.simulateScheduledPayment(invoice.getId()))
				.thenReturn(attempt(invoice.getId(), firstAttempt.plusDays(1)));

		int processed = service.processDueRetries(firstAttempt.plusDays(1));

		assertEquals(1, processed);
		verify(paymentService).simulateScheduledPayment(invoice.getId());
	}

	@Test
	void doesNotRetryBeforeTheConfiguredDay() {
		OffsetDateTime firstAttempt = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		Invoice invoice = pastDueInvoice(UUID.randomUUID(), UUID.randomUUID(), firstAttempt);
		when(invoiceRepository.findAllByStatus(InvoiceStatus.PAST_DUE)).thenReturn(List.of(invoice));
		when(attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoice.getId()))
				.thenReturn(List.of(attempt(invoice.getId(), firstAttempt)));

		int processed = service.processDueRetries(firstAttempt.plusHours(23));

		assertEquals(0, processed);
		verifyNoInteractions(paymentService);
	}

	@Test
	void overdueRetriesCannotRunBackToBack() {
		OffsetDateTime firstAttempt = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime now = firstAttempt.plusDays(10);
		Invoice invoice = pastDueInvoice(UUID.randomUUID(), UUID.randomUUID(), firstAttempt);
		when(invoiceRepository.findAllByStatus(InvoiceStatus.PAST_DUE)).thenReturn(List.of(invoice));
		when(attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoice.getId()))
				.thenReturn(List.of(attempt(invoice.getId(), now), attempt(invoice.getId(), firstAttempt)));

		assertEquals(0, service.processDueRetries(now));
		verifyNoInteractions(paymentService);
	}

	@Test
	void marksSubscriptionUnpaidAfterFinalFailedAttempt() {
		OffsetDateTime firstAttempt = OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		UUID subscriptionId = UUID.randomUUID();
		Invoice invoice = pastDueInvoice(UUID.randomUUID(), subscriptionId, firstAttempt);
		List<PaymentAttempt> attempts = new ArrayList<>();
		for (int day : List.of(7, 5, 3, 1, 0)) {
			attempts.add(attempt(invoice.getId(), firstAttempt.plusDays(day)));
		}
		Subscription subscription = new Subscription(
				SubscriptionStatus.PAST_DUE, firstAttempt, firstAttempt.plusDays(30), null, BigDecimal.ZERO);
		when(invoiceRepository.findAllByStatus(InvoiceStatus.PAST_DUE)).thenReturn(List.of(invoice));
		when(attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoice.getId())).thenReturn(attempts);
		when(subscriptionRepository.findById(subscriptionId)).thenReturn(Optional.of(subscription));

		int processed = service.processDueRetries(firstAttempt.plusDays(7));

		assertEquals(1, processed);
		assertEquals(SubscriptionStatus.UNPAID, subscription.getStatus());
	}

	private Invoice pastDueInvoice(UUID invoiceId, UUID subscriptionId, OffsetDateTime at) {
		Invoice invoice = new Invoice(subscriptionId, "INV-TEST", InvoiceType.SUBSCRIPTION,
				"USD", BigDecimal.valueOf(1000), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(1000), at, at.plusDays(30));
		ReflectionTestUtils.setField(invoice, "id", invoiceId);
		invoice.finalizeInvoice(at);
		invoice.markPastDue();
		return invoice;
	}

	private PaymentAttempt attempt(UUID invoiceId, OffsetDateTime at) {
		PaymentAttempt attempt = new PaymentAttempt(invoiceId, BigDecimal.valueOf(1000), "USD", PaymentStatus.FAILED, "failed");
		ReflectionTestUtils.setField(attempt, "attemptedAt", at);
		return attempt;
	}
}
