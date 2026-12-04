package com.chebh.billing.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.domain.InvoiceType;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionItemRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.usage.service.UsageBillingService;

class RenewalServiceTest {

	private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
	private final SubscriptionItemRepository itemRepository = mock(SubscriptionItemRepository.class);
	private final PlanRepository planRepository = mock(PlanRepository.class);
	private final InvoiceService invoiceService = mock(InvoiceService.class);
	private final PaymentService paymentService = mock(PaymentService.class);
	private final UsageBillingService usageBillingService = mock(UsageBillingService.class);
	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private final RenewalService service = new RenewalService(
			subscriptionRepository, itemRepository, planRepository, invoiceService,
			paymentService, usageBillingService, meterRegistry);

	@Test
	void renewsDueSubscriptionAndChargesItsNextPeriod() {
		OffsetDateTime now = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime oldPeriodEnd = now.minusDays(2);
		UUID subscriptionId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		UUID invoiceId = UUID.randomUUID();
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, oldPeriodEnd.minusMonths(1), oldPeriodEnd, null, BigDecimal.ZERO);
		ReflectionTestUtils.setField(subscription, "id", subscriptionId);
		SubscriptionItem item = new SubscriptionItem(subscriptionId, planId, 3);
		Plan plan = new Plan("Pro", "PRO", null, PricingModel.PER_SEAT,
				PlanInterval.MONTHLY, BigDecimal.valueOf(2500), "USD", 0);
		ReflectionTestUtils.setField(plan, "id", planId);
		Invoice invoice = new Invoice(subscriptionId, "INV-TEST", InvoiceType.SUBSCRIPTION,
				"USD", BigDecimal.valueOf(7500), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(7500), now, now.plusDays(30));
		invoice.finalizeInvoice(now);
		ReflectionTestUtils.setField(invoice, "id", invoiceId);

		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.ACTIVE, now)).thenReturn(List.of(subscription));
		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.TRIALING, now)).thenReturn(List.of());
		when(itemRepository.findBySubscriptionId(subscriptionId)).thenReturn(Optional.of(item));
		when(planRepository.findById(planId)).thenReturn(Optional.of(plan));
		when(invoiceService.createSubscriptionInvoice(subscription, plan, 3)).thenReturn(invoice);

		int processed = service.processDueRenewals(now);

		assertEquals(1, processed);
		assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
		assertEquals(oldPeriodEnd, subscription.getCurrentPeriodStart());
		assertEquals(oldPeriodEnd.plusMonths(1), subscription.getCurrentPeriodEnd());
		assertEquals(1, meterRegistry.timer("billing.renewal.lag").count());
		assertEquals(172800.0, meterRegistry.timer("billing.renewal.lag").totalTime(java.util.concurrent.TimeUnit.SECONDS));
		verify(paymentService).simulateScheduledPayment(invoiceId);
	}

	@Test
	void cancelsAtPeriodEndWithoutCreatingAnotherInvoice() {
		OffsetDateTime now = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime oldPeriodEnd = now.minusDays(1);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, oldPeriodEnd.minusMonths(1), oldPeriodEnd, null, BigDecimal.ZERO);
		subscription.cancelAtPeriodEnd(null);
		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.ACTIVE, now)).thenReturn(List.of(subscription));
		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.TRIALING, now)).thenReturn(List.of());

		int processed = service.processDueRenewals(now);

		assertEquals(1, processed);
		assertEquals(SubscriptionStatus.CANCELED, subscription.getStatus());
		verify(invoiceService, never()).createSubscriptionInvoice(
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyInt());
		verify(paymentService, never()).simulateScheduledPayment(org.mockito.ArgumentMatchers.any());
	}

	@Test
	void autoSettledCreditInvoiceDoesNotAttemptPayment() {
		OffsetDateTime now = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		OffsetDateTime oldPeriodEnd = now.minusDays(2);
		UUID subscriptionId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, oldPeriodEnd.minusMonths(1), oldPeriodEnd, null, BigDecimal.ZERO);
		ReflectionTestUtils.setField(subscription, "id", subscriptionId);
		SubscriptionItem item = new SubscriptionItem(subscriptionId, planId, 3);
		Plan plan = new Plan("Pro", "PRO", null, PricingModel.PER_SEAT,
				PlanInterval.MONTHLY, BigDecimal.valueOf(2500), "USD", 0);
		ReflectionTestUtils.setField(plan, "id", planId);
		Invoice invoice = new Invoice(subscriptionId, "INV-TEST", InvoiceType.SUBSCRIPTION,
				"USD", BigDecimal.valueOf(-500), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(-500), now, now.plusDays(30));
		invoice.finalizeInvoice(now);
		invoice.markPaid(now);

		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.ACTIVE, now)).thenReturn(List.of(subscription));
		when(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.TRIALING, now)).thenReturn(List.of());
		when(itemRepository.findBySubscriptionId(subscriptionId)).thenReturn(Optional.of(item));
		when(planRepository.findById(planId)).thenReturn(Optional.of(plan));
		when(invoiceService.createSubscriptionInvoice(subscription, plan, 3)).thenReturn(invoice);

		assertEquals(1, service.processDueRenewals(now));

		verify(paymentService, never()).simulateScheduledPayment(org.mockito.ArgumentMatchers.any());
	}
}
