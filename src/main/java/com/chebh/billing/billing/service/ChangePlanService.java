package com.chebh.billing.billing.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.invoice.service.ProrationService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.service.SubscriptionService;
import com.chebh.billing.subscription.web.dto.ChangePlanRequest;
import com.chebh.billing.subscription.web.dto.QuantityUpdateRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class ChangePlanService {

	private final SubscriptionService subscriptionService;
	private final TenantService tenantService;
	private final InvoiceService invoiceService;
	private final ProrationService prorationService;
	private final WebhookEventPublisher webhookEventPublisher;

	public ChangePlanService(SubscriptionService subscriptionService, TenantService tenantService,
			InvoiceService invoiceService, ProrationService prorationService,
			WebhookEventPublisher webhookEventPublisher) {
		this.subscriptionService = subscriptionService;
		this.tenantService = tenantService;
		this.invoiceService = invoiceService;
		this.prorationService = prorationService;
		this.webhookEventPublisher = webhookEventPublisher;
	}

	@Transactional
	public SubscriptionResponse changePlan(UUID subscriptionId, ChangePlanRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan newPlan = subscriptionService.requireActivePlan(request.planId());
		return update(subscriptionId, newPlan, request.quantity(), request.immediateProration());
	}

	@Transactional
	public SubscriptionResponse updateQuantity(UUID subscriptionId, QuantityUpdateRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		SubscriptionItem item = subscriptionService.requireItem(subscriptionId);
		Plan plan = subscriptionService.requireActivePlan(item.getPlanId());
		return update(subscriptionId, plan, request.quantity(), request.immediateProration());
	}

	private SubscriptionResponse update(UUID subscriptionId, Plan newPlan, int newQuantity,
			boolean immediateProration) {
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		if (subscription.getStatus() != SubscriptionStatus.ACTIVE || subscription.isCancelAtPeriodEnd()) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Only active subscriptions without a scheduled cancellation can be changed");
		}

		SubscriptionItem item = subscriptionService.requireItem(subscriptionId);
		Plan oldPlan = subscriptionService.requirePlan(item.getPlanId());
		if (oldPlan.getBillingInterval() != newPlan.getBillingInterval()
				|| !oldPlan.getCurrency().equals(newPlan.getCurrency())) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Plan changes must keep the same billing interval and currency");
		}

		Invoice prorationInvoice = null;
		if (immediateProration) {
			OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
			ProrationService.ProrationResult proration = prorationService.calculate(
					oldPlan.getAmountMinor(), item.getQuantity(),
					newPlan.getAmountMinor(), newQuantity,
					subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(), now);
			prorationInvoice = invoiceService.createProrationInvoice(subscription, newPlan,
					proration.netMinor(), now, subscription.getCurrentPeriodEnd()).orElse(null);
		}

		item.changePlan(newPlan.getId(), newQuantity);
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return SubscriptionResponse.from(subscription, item,
				prorationInvoice == null ? null : prorationInvoice.getId());
	}
}
