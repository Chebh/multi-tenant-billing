package com.chebh.billing.subscription.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class SubscriptionLifecycleServiceTest {

	private final SubscriptionService subscriptionService = mock(SubscriptionService.class);
	private final TenantService tenantService = mock(TenantService.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final SubscriptionLifecycleService service = new SubscriptionLifecycleService(
			subscriptionService, tenantService, webhookEventPublisher, idempotencyService, auditLogService);

	@AfterEach
	void clearTenantContext() {
		TenantContext.clear();
	}

	@Test
	void repeatedPauseRequestDoesNotRepeatMutationOrEvent() {
		UUID tenantId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		Subscription subscription = mock(Subscription.class);
		SubscriptionItem item = mock(SubscriptionItem.class);
		TenantContext.setTenantId(tenantId);
		when(idempotencyService.normalizeKey("pause-once")).thenReturn("pause-once");
		when(idempotencyService.reserveOrLoad("pause-once", "subscription_pause",
				subscriptionId.toString())).thenReturn(Optional.of(
						new IdempotencyService.Reservation(subscriptionId, null)));
		when(subscriptionService.requireSubscription(subscriptionId)).thenReturn(subscription);
		when(subscriptionService.requireItem(subscriptionId)).thenReturn(item);
		when(subscription.getId()).thenReturn(subscriptionId);
		when(item.getPlanId()).thenReturn(planId);
		when(item.getQuantity()).thenReturn(1);

		var response = service.pause(subscriptionId, "pause-once");

		assertEquals(subscriptionId, response.id());
		assertNull(response.invoiceId());
		verify(subscription, never()).pause();
		verify(webhookEventPublisher, never()).enqueue(any(), any());
	}
}
