package com.chebh.billing.subscription.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.web.dto.CancelSubscriptionRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class SubscriptionLifecycleService {

	private final SubscriptionService subscriptionService;
	private final TenantService tenantService;
	private final WebhookEventPublisher webhookEventPublisher;
	private final IdempotencyService idempotencyService;
	private final AuditLogService auditLogService;

	public SubscriptionLifecycleService(SubscriptionService subscriptionService, TenantService tenantService,
			WebhookEventPublisher webhookEventPublisher, IdempotencyService idempotencyService,
			AuditLogService auditLogService) {
		this.subscriptionService = subscriptionService;
		this.tenantService = tenantService;
		this.webhookEventPublisher = webhookEventPublisher;
		this.idempotencyService = idempotencyService;
		this.auditLogService = auditLogService;
	}

	@Transactional
	public SubscriptionResponse cancel(UUID subscriptionId, CancelSubscriptionRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		if (subscription.getStatus() == SubscriptionStatus.CANCELED) {
			return response(subscription);
		}
		if (request.atPeriodEnd()) {
			subscription.cancelAtPeriodEnd(request.reason());
			auditLogService.record("subscription.cancellation_scheduled", "subscription", subscriptionId);
		} else {
			subscription.cancelImmediately(OffsetDateTime.now(ZoneOffset.UTC), request.reason());
			auditLogService.record("subscription.canceled", "subscription", subscriptionId);
		}
		webhookEventPublisher.enqueue(subscription.getStatus() == SubscriptionStatus.CANCELED
				? WebhookEventType.SUBSCRIPTION_CANCELED : WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse cancel(UUID subscriptionId, CancelSubscriptionRequest request, String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_cancel",
				subscriptionId + ":" + request.atPeriodEnd() + ":" + request.reason(),
				subscriptionId, () -> cancel(subscriptionId, request));
	}

	@Transactional
	public SubscriptionResponse reactivate(UUID subscriptionId) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		if (!subscription.isCancelAtPeriodEnd() && subscription.getStatus() != SubscriptionStatus.CANCELED) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Subscription is not canceled");
		}
		if (!subscription.getCurrentPeriodEnd().isAfter(now)) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"An ended subscription cannot be reactivated; create a new subscription");
		}
		subscription.reactivate(now);
		auditLogService.record("subscription.reactivated", "subscription", subscriptionId);
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse reactivate(UUID subscriptionId, String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_reactivate", subscriptionId.toString(),
				subscriptionId, () -> reactivate(subscriptionId));
	}

	@Transactional
	public SubscriptionResponse pause(UUID subscriptionId) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		subscription.pause();
		auditLogService.record("subscription.paused", "subscription", subscriptionId);
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse pause(UUID subscriptionId, String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_pause", subscriptionId.toString(),
				subscriptionId, () -> pause(subscriptionId));
	}

	@Transactional
	public SubscriptionResponse resume(UUID subscriptionId) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		subscription.resume(OffsetDateTime.now(ZoneOffset.UTC));
		auditLogService.record("subscription.resumed", "subscription", subscriptionId);
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_UPDATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse resume(UUID subscriptionId, String idempotencyKey) {
		return idempotent(idempotencyKey, "subscription_resume", subscriptionId.toString(),
				subscriptionId, () -> resume(subscriptionId));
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

	private SubscriptionResponse response(Subscription subscription) {
		SubscriptionItem item = subscriptionService.requireItem(subscription.getId());
		return SubscriptionResponse.from(subscription, item, null);
	}
}
