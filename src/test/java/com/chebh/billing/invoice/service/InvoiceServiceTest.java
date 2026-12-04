package com.chebh.billing.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceLine;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceLineRepository;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class InvoiceServiceTest {

	private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
	private final InvoiceLineRepository invoiceLineRepository = mock(InvoiceLineRepository.class);
	private final InvoiceNumberService invoiceNumberService = mock(InvoiceNumberService.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final InvoiceService service = new InvoiceService(
			invoiceRepository, invoiceLineRepository, invoiceNumberService,
			webhookEventPublisher, auditLogService, idempotencyService);

	@Test
	void flatPriceDoesNotMultiplyBySubscriptionQuantity() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		Invoice invoice = service.createSubscriptionInvoice(
				subscription(), plan(PricingModel.FLAT), 5);

		ArgumentCaptor<InvoiceLine> line = ArgumentCaptor.forClass(InvoiceLine.class);
		verify(invoiceLineRepository).save(line.capture());
		assertEquals(BigDecimal.valueOf(1_000), invoice.getSubtotalMinor());
		assertEquals(1, line.getValue().getQuantity());
	}

	@Test
	void perSeatPriceMultipliesBySubscriptionQuantity() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		Invoice invoice = service.createSubscriptionInvoice(
				subscription(), plan(PricingModel.PER_SEAT), 5);

		ArgumentCaptor<InvoiceLine> line = ArgumentCaptor.forClass(InvoiceLine.class);
		verify(invoiceLineRepository).save(line.capture());
		assertEquals(BigDecimal.valueOf(5_000), invoice.getSubtotalMinor());
		assertEquals(5, line.getValue().getQuantity());
	}

	@Test
	void roundsTaxAtHalfMinorUnitUp() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, now, now.plusDays(30), null, new BigDecimal("0.05"));

		Invoice invoice = service.createSubscriptionInvoice(subscription, plan(PricingModel.FLAT), 1);

		assertEquals(BigDecimal.ONE, invoice.getTaxMinor());
		assertEquals(BigDecimal.valueOf(1001), invoice.getTotalMinor());
	}

	@Test
	void nextSubscriptionInvoiceIncludesAndClearsDeferredProration() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		Subscription subscription = subscription();
		subscription.addPendingProration(BigDecimal.valueOf(500));

		Invoice invoice = service.createSubscriptionInvoice(
				subscription, plan(PricingModel.PER_SEAT), 3);

		ArgumentCaptor<InvoiceLine> line = ArgumentCaptor.forClass(InvoiceLine.class);
		verify(invoiceLineRepository, times(2)).save(line.capture());
		assertEquals(BigDecimal.valueOf(3_500), invoice.getSubtotalMinor());
		assertEquals(3, line.getAllValues().get(0).getQuantity());
		assertEquals(BigDecimal.valueOf(3_000), line.getAllValues().get(0).getAmountMinor());
		assertEquals("Deferred proration adjustment", line.getAllValues().get(1).getDescription());
		assertEquals(1, line.getAllValues().get(1).getQuantity());
		assertEquals(BigDecimal.valueOf(500), line.getAllValues().get(1).getAmountMinor());
		assertEquals(BigDecimal.ZERO, subscription.getPendingProrationMinor());
	}

	@Test
	void rejectsUsagePricingUntilUsageMeteringIsEnabled() {
		assertThrows(BusinessException.class, () -> service.createSubscriptionInvoice(
				subscription(), plan(PricingModel.USAGE), 5));

		verify(invoiceNumberService, never()).nextNumber();
		verify(invoiceRepository, never()).saveAndFlush(any(Invoice.class));
	}

	@Test
	void creditInvoiceIsSettledWithoutPaymentAttempt() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));
		Subscription subscription = subscription();
		subscription.addPendingProration(BigDecimal.valueOf(-4_000));

		Invoice invoice = service.createSubscriptionInvoice(
				subscription, plan(PricingModel.PER_SEAT), 3);

		assertEquals(BigDecimal.valueOf(-1_000), invoice.getTotalMinor());
		assertEquals(InvoiceStatus.PAID, invoice.getStatus());
	}

	private Subscription subscription() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		return new Subscription(SubscriptionStatus.ACTIVE, now, now.plusDays(30), null, BigDecimal.ZERO);
	}

	private Plan plan(PricingModel pricingModel) {
		return new Plan("Starter", "STARTER", null, pricingModel, PlanInterval.MONTHLY, BigDecimal.valueOf(1_000), "USD", 0);
	}
}
