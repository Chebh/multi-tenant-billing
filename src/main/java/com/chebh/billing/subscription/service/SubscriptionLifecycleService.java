package com.chebh.billing.subscription.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.web.dto.CancelSubscriptionRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;
import com.chebh.billing.tenant.service.TenantService;

@Service
public class SubscriptionLifecycleService {

	private final SubscriptionService subscriptionService;
	private final TenantService tenantService;

	public SubscriptionLifecycleService(SubscriptionService subscriptionService, TenantService tenantService) {
		this.subscriptionService = subscriptionService;
		this.tenantService = tenantService;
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
		} else {
			subscription.cancelImmediately(OffsetDateTime.now(ZoneOffset.UTC), request.reason());
		}
		return response(subscription);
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
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse pause(UUID subscriptionId) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		subscription.pause();
		return response(subscription);
	}

	@Transactional
	public SubscriptionResponse resume(UUID subscriptionId) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = subscriptionService.requireSubscription(subscriptionId);
		subscription.resume(OffsetDateTime.now(ZoneOffset.UTC));
		return response(subscription);
	}

	private SubscriptionResponse response(Subscription subscription) {
		SubscriptionItem item = subscriptionService.requireItem(subscription.getId());
		return SubscriptionResponse.from(subscription, item, null);
	}
}
