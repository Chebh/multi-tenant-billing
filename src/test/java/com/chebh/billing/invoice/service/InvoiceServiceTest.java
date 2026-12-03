package com.chebh.billing.invoice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceLine;
import com.chebh.billing.invoice.repository.InvoiceLineRepository;
import com.chebh.billing.invoice.repository.InvoiceRepository;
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
	private final InvoiceService service = new InvoiceService(
			invoiceRepository, invoiceLineRepository, invoiceNumberService, webhookEventPublisher);

	@Test
	void flatPriceDoesNotMultiplyBySubscriptionQuantity() {
		when(invoiceNumberService.nextNumber()).thenReturn("INV-ACME-000001");
		when(invoiceRepository.saveAndFlush(any(Invoice.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		Invoice invoice = service.createSubscriptionInvoice(
				subscription(), plan(PricingModel.FLAT), 5);

		ArgumentCaptor<InvoiceLine> line = ArgumentCaptor.forClass(InvoiceLine.class);
		verify(invoiceLineRepository).save(line.capture());
		assertEquals(1_000, invoice.getSubtotalMinor());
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
		assertEquals(5_000, invoice.getSubtotalMinor());
		assertEquals(5, line.getValue().getQuantity());
	}

	@Test
	void rejectsUsagePricingUntilUsageMeteringIsEnabled() {
		assertThrows(BusinessException.class, () -> service.createSubscriptionInvoice(
				subscription(), plan(PricingModel.USAGE), 5));

		verify(invoiceNumberService, never()).nextNumber();
		verify(invoiceRepository, never()).saveAndFlush(any(Invoice.class));
	}

	private Subscription subscription() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		return new Subscription(SubscriptionStatus.ACTIVE, now, now.plusDays(30), null, BigDecimal.ZERO);
	}

	private Plan plan(PricingModel pricingModel) {
		return new Plan("Starter", "STARTER", null, pricingModel, PlanInterval.MONTHLY, 1_000, "USD", 0);
	}
}
