package com.chebh.billing.subscription.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.repository.SubscriptionItemRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.subscription.web.dto.SubscriptionCreateRequest;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class SubscriptionServiceTest {

	private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
	private final SubscriptionItemRepository itemRepository = mock(SubscriptionItemRepository.class);
	private final PlanRepository planRepository = mock(PlanRepository.class);
	private final TenantService tenantService = mock(TenantService.class);
	private final InvoiceService invoiceService = mock(InvoiceService.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final SubscriptionService service = new SubscriptionService(
			subscriptionRepository, itemRepository, planRepository, tenantService,
			invoiceService, webhookEventPublisher, idempotencyService, auditLogService);

	@AfterEach
	void clearTenantContext() {
		TenantContext.clear();
	}

	@Test
	void repeatedCreateRequestReturnsOriginalSubscriptionAndInvoice() {
		UUID tenantId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		UUID invoiceId = UUID.randomUUID();
		SubscriptionCreateRequest request = new SubscriptionCreateRequest(
				planId, 2, 14, new BigDecimal("0.00"));
		Subscription subscription = mock(Subscription.class);
		when(subscription.getId()).thenReturn(subscriptionId);
		SubscriptionItem item = new SubscriptionItem(subscriptionId, planId, 2);
		TenantContext.setTenantId(tenantId);
		when(idempotencyService.normalizeKey("create-once")).thenReturn("create-once");
		when(idempotencyService.reserveOrLoad("create-once", "subscription_create",
				planId + ":2:14:0")).thenReturn(Optional.of(
						new IdempotencyService.Reservation(subscriptionId, invoiceId)));
		when(subscriptionRepository.findById(subscriptionId)).thenReturn(Optional.of(subscription));
		when(itemRepository.findBySubscriptionId(subscriptionId)).thenReturn(Optional.of(item));

		var response = service.create(request, "create-once");

		assertEquals(subscriptionId, response.id());
		assertEquals(invoiceId, response.invoiceId());
		verify(subscriptionRepository, never()).saveAndFlush(any(Subscription.class));
		verify(invoiceService, never()).createSubscriptionInvoice(
				any(Subscription.class), any(Plan.class), anyInt());
	}
}
