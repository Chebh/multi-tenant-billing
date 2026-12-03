package com.chebh.billing.billing.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.invoice.service.ProrationService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.shared.exception.BusinessException;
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
	private final IdempotencyService idempotencyService;
	private final AuditLogService auditLogService;

	public ChangePlanService(SubscriptionService subscriptionService, TenantService tenantService,
			InvoiceService invoiceService, ProrationService prorationService,
			WebhookEventPublisher webhookEventPublisher, IdempotencyService idempotencyService,
			AuditLogService auditLogService) {
		this.subscriptionService = subscriptionService;
		this.tenantService = tenantService;
		this.invoiceService = invoiceService;
		this.prorationService = prorationService;
		this.webhookEventPublisher = webhookEventPublisher;
		this.idempotencyService = idempotencyService;
		this.auditLogService = auditLogService;
	}

	@Transactional
	public SubscriptionResponse changePlan(UUID subscriptionId, ChangePlanRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan newPlan = subscriptionService.requireActivePlan(request.planId());
		return update(subscriptionId, newPlan, request.quantity(), request.immediateProration(),
				"subscription.plan_changed");
	}

	@Transactional
	public SubscriptionResponse changePlan(UUID subscriptionId, ChangePlanRequest request, String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_plan_change",
				subscriptionId + ":" + request.planId() + ":" + request.quantity() + ":"
						+ request.immediateProration(),
				subscriptionId, () -> changePlan(subscriptionId, request));
	}

	@Transactional
	public SubscriptionResponse updateQuantity(UUID subscriptionId, QuantityUpdateRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		SubscriptionItem item = subscriptionService.requireItem(subscriptionId);
		Plan plan = subscriptionService.requireActivePlan(item.getPlanId());
		return update(subscriptionId, plan, request.quantity(), request.immediateProration(),
				"subscription.quantity_changed");
	}

	@Transactional
	public SubscriptionResponse updateQuantity(UUID subscriptionId, QuantityUpdateRequest request,
			String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_quantity_update",
				subscriptionId + ":" + request.quantity() + ":" + request.immediateProration(),
				subscriptionId, () -> updateQuantity(subscriptionId, request));
	}

	private SubscriptionResponse idempotent(String idempotencyKey, String operation,
			String requestFingerprint, UUID subscriptionId, Supplier<SubscriptionResponse> action) {
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			return action.get();
		}
		String key = idempotencyKey.trim();
		if (key.length() > 255) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key must be 255 characters or fewer");
		}
		var existing = idempotencyService.reserveOrLoad(key, operation, requestFingerprint);
		if (existing.isPresent()) {
			tenantService.requireActive(TenantContext.requireTenantId());
			Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
			SubscriptionItem item = subscriptionService.requireItem(subscriptionId);
			return SubscriptionResponse.from(subscription, item, existing.get().relatedResourceId());
		}
		SubscriptionResponse response = action.get();
		idempotencyService.complete(key, operation, subscriptionId, response.invoiceId());
		return response;
	}

	private SubscriptionResponse update(UUID subscriptionId, Plan newPlan, int newQuantity,
			boolean immediateProration, String auditAction) {
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		if (subscription.getStatus() != SubscriptionStatus.ACTIVE || subscription.isCancelAtPeriodEnd()) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Only active subscriptions without a scheduled cancellation can be changed");
		}

		SubscriptionItem item = subscriptionService.requireItem(subscriptionId);
		Plan oldPlan = subscriptionService.requirePlan(item.getPlanId());
		int oldBilledQuantity = billedQuantity(oldPlan, item.getQuantity());
		int newBilledQuantity = billedQuantity(newPlan, newQuantity);
		if (oldPlan.getBillingInterval() != newPlan.getBillingInterval()
				|| !oldPlan.getCurrency().equals(newPlan.getCurrency())) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Plan changes must keep the same billing interval and currency");
		}

		Invoice prorationInvoice = null;
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		ProrationService.ProrationResult proration = prorationService.calculate(
				oldPlan.getAmountMinor(), oldBilledQuantity,
				newPlan.getAmountMinor(), newBilledQuantity,
				subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(), now);
		if (immediateProration) {
			prorationInvoice = invoiceService.createProrationInvoice(subscription, newPlan,
					proration.netMinor(), now, subscription.getCurrentPeriodEnd()).orElse(null);
		} else {
			subscription.addPendingProration(proration.netMinor());
		}

		item.changePlan(newPlan.getId(), newQuantity);
		auditLogService.record(auditAction, "subscription", subscriptionId);
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return SubscriptionResponse.from(subscription, item,
				prorationInvoice == null ? null : prorationInvoice.getId());
	}

	private int billedQuantity(Plan plan, int requestedQuantity) {
		return switch (plan.getPricingModel()) {
			case FLAT -> 1;
			case PER_SEAT -> requestedQuantity;
			case USAGE -> throw new BusinessException(ErrorCode.INVALID_STATE,
					"Usage-based plans require usage metering, which is not enabled");
		};
	}
}
