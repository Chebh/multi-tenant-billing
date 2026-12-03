package com.chebh.billing.billing.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.invoice.service.ProrationService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.service.SubscriptionService;
import com.chebh.billing.subscription.web.dto.ChangePlanRequest;
import com.chebh.billing.subscription.web.dto.QuantityUpdateRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class ChangePlanServiceTest {

	private final SubscriptionService subscriptionService = mock(SubscriptionService.class);
	private final TenantService tenantService = mock(TenantService.class);
	private final InvoiceService invoiceService = mock(InvoiceService.class);
	private final ProrationService prorationService = mock(ProrationService.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final ChangePlanService service = new ChangePlanService(
			subscriptionService, tenantService, invoiceService, prorationService,
			webhookEventPublisher, idempotencyService, auditLogService);

	@AfterEach
	void clearTenantContext() {
		TenantContext.clear();
	}

	@Test
	void repeatedQuantityChangeReplaysTheOriginalProrationInvoice() {
		UUID tenantId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		UUID invoiceId = UUID.randomUUID();
		var reservation = new IdempotencyService.Reservation(subscriptionId, invoiceId, "snapshot");
		var original = new SubscriptionResponse(subscriptionId, planId, 4, null, null, null, null, false, invoiceId);
		TenantContext.setTenantId(tenantId);
		when(idempotencyService.normalizeKey("quantity-once")).thenReturn("quantity-once");
		when(idempotencyService.reserveOrLoad("quantity-once", "subscription_quantity_update",
				subscriptionId + ":4:true")).thenReturn(Optional.of(reservation));
		when(idempotencyService.originalResponse(reservation, SubscriptionResponse.class)).thenReturn(original);

		var response = service.updateQuantity(subscriptionId, new QuantityUpdateRequest(4, true), "quantity-once");

		assertEquals(subscriptionId, response.id());
		assertEquals(invoiceId, response.invoiceId());
		verify(subscriptionService, never()).requireActivePlan(any());
		verify(invoiceService, never()).createProrationInvoice(any(), any(), any(), any(), any());
	}

	@Test
	void flatPlanProrationIgnoresQuantityChanges() {
		UUID tenantId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		UUID oldPlanId = UUID.randomUUID();
		UUID newPlanId = UUID.randomUUID();
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, now.minusDays(15), now.plusDays(15), null, BigDecimal.ZERO);
		SubscriptionItem item = new SubscriptionItem(subscriptionId, oldPlanId, 5);
		Plan oldPlan = mock(Plan.class);
		Plan newPlan = mock(Plan.class);
		TenantContext.setTenantId(tenantId);
		when(subscriptionService.requireActivePlan(newPlanId)).thenReturn(newPlan);
		when(subscriptionService.requireSubscription(subscriptionId)).thenReturn(subscription);
		when(subscriptionService.requireItem(subscriptionId)).thenReturn(item);
		when(subscriptionService.requirePlan(oldPlanId)).thenReturn(oldPlan);
		when(oldPlan.getPricingModel()).thenReturn(PricingModel.FLAT);
		when(newPlan.getPricingModel()).thenReturn(PricingModel.FLAT);
		when(oldPlan.getAmountMinor()).thenReturn(BigDecimal.valueOf(1_000));
		when(newPlan.getAmountMinor()).thenReturn(BigDecimal.valueOf(2_000));
		when(oldPlan.getBillingInterval()).thenReturn(PlanInterval.MONTHLY);
		when(newPlan.getBillingInterval()).thenReturn(PlanInterval.MONTHLY);
		when(oldPlan.getCurrency()).thenReturn("USD");
		when(newPlan.getCurrency()).thenReturn("USD");
		when(newPlan.getName()).thenReturn("Pro");
		when(prorationService.calculate(eq(BigDecimal.valueOf(1_000)), eq(1), eq(BigDecimal.valueOf(2_000)), eq(1),
				any(), any(), any())).thenReturn(new ProrationService.ProrationResult(
						BigDecimal.valueOf(500), BigDecimal.valueOf(1_000), BigDecimal.valueOf(500)));
		when(invoiceService.createProrationInvoice(any(), any(), any(), any(), any()))
				.thenReturn(Optional.empty());

		service.changePlan(subscriptionId, new ChangePlanRequest(newPlanId, 20, true));

		verify(prorationService).calculate(
				eq(BigDecimal.valueOf(1_000)), eq(1), eq(BigDecimal.valueOf(2_000)), eq(1), any(), any(), any());
	}

	@Test
	void deferredPlanChangeStoresProrationForTheNextInvoice() {
		UUID tenantId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		UUID oldPlanId = UUID.randomUUID();
		UUID newPlanId = UUID.randomUUID();
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, now.minusDays(15), now.plusDays(15), null, BigDecimal.ZERO);
		SubscriptionItem item = new SubscriptionItem(subscriptionId, oldPlanId, 5);
		Plan oldPlan = mock(Plan.class);
		Plan newPlan = mock(Plan.class);
		TenantContext.setTenantId(tenantId);
		when(subscriptionService.requireActivePlan(newPlanId)).thenReturn(newPlan);
		when(subscriptionService.requireSubscription(subscriptionId)).thenReturn(subscription);
		when(subscriptionService.requireItem(subscriptionId)).thenReturn(item);
		when(subscriptionService.requirePlan(oldPlanId)).thenReturn(oldPlan);
		when(oldPlan.getPricingModel()).thenReturn(PricingModel.FLAT);
		when(newPlan.getPricingModel()).thenReturn(PricingModel.FLAT);
		when(oldPlan.getAmountMinor()).thenReturn(BigDecimal.valueOf(1_000));
		when(newPlan.getAmountMinor()).thenReturn(BigDecimal.valueOf(2_000));
		when(oldPlan.getBillingInterval()).thenReturn(PlanInterval.MONTHLY);
		when(newPlan.getBillingInterval()).thenReturn(PlanInterval.MONTHLY);
		when(oldPlan.getCurrency()).thenReturn("USD");
		when(newPlan.getCurrency()).thenReturn("USD");
		when(prorationService.calculate(eq(BigDecimal.valueOf(1_000)), eq(1), eq(BigDecimal.valueOf(2_000)), eq(1),
				any(), any(), any())).thenReturn(new ProrationService.ProrationResult(
						BigDecimal.valueOf(500), BigDecimal.valueOf(1_000), BigDecimal.valueOf(500)));

		service.changePlan(subscriptionId, new ChangePlanRequest(newPlanId, 20, false));

		assertEquals(BigDecimal.valueOf(500), subscription.getPendingProrationMinor());
		verify(invoiceService, never()).createProrationInvoice(any(), any(), any(), any(), any());
	}
}
