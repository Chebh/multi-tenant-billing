package com.chebh.billing.subscription.service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionItemRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.subscription.web.dto.SubscriptionCreateRequest;
import com.chebh.billing.subscription.web.dto.SubscriptionResponse;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class SubscriptionService {

	private final SubscriptionRepository subscriptionRepository;
	private final SubscriptionItemRepository itemRepository;
	private final PlanRepository planRepository;
	private final TenantService tenantService;
	private final InvoiceService invoiceService;
	private final WebhookEventPublisher webhookEventPublisher;

	public SubscriptionService(SubscriptionRepository subscriptionRepository,
			SubscriptionItemRepository itemRepository, PlanRepository planRepository,
			TenantService tenantService, InvoiceService invoiceService,
			WebhookEventPublisher webhookEventPublisher) {
		this.subscriptionRepository = subscriptionRepository;
		this.itemRepository = itemRepository;
		this.planRepository = planRepository;
		this.tenantService = tenantService;
		this.invoiceService = invoiceService;
		this.webhookEventPublisher = webhookEventPublisher;
	}

	@Transactional
	public SubscriptionResponse create(SubscriptionCreateRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan plan = requireActivePlan(request.planId());
		int trialDays = request.trialDays() == null ? plan.getTrialDays() : request.trialDays();
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		OffsetDateTime trialEndsAt = trialDays == 0 ? null : now.plusDays(trialDays);
		OffsetDateTime periodEnd = trialEndsAt != null ? trialEndsAt : nextPeriod(now, plan.getBillingInterval());
		SubscriptionStatus status = trialEndsAt == null
				? SubscriptionStatus.ACTIVE
				: SubscriptionStatus.TRIALING;
		BigDecimal taxPercentage = request.taxPercentage() == null ? BigDecimal.ZERO : request.taxPercentage();

		Subscription subscription = subscriptionRepository.saveAndFlush(
				new Subscription(status, now, periodEnd, trialEndsAt, taxPercentage));
		SubscriptionItem item = itemRepository.saveAndFlush(
				new SubscriptionItem(subscription.getId(), plan.getId(), request.quantity()));
		Invoice invoice = trialEndsAt == null
				? invoiceService.createSubscriptionInvoice(subscription, plan, request.quantity())
				: null;
		webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_CREATED,
				"{\"subscription_id\":\"" + subscription.getId() + "\"}");
		return SubscriptionResponse.from(subscription, item, invoice == null ? null : invoice.getId());
	}

	@Transactional(readOnly = true)
	public SubscriptionResponse get(UUID id) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Subscription subscription = requireSubscription(id);
		SubscriptionItem item = requireItem(id);
		return SubscriptionResponse.from(subscription, item, null);
	}

	@Transactional(readOnly = true)
	public Subscription requireSubscription(UUID id) {
		return subscriptionRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.SUBSCRIPTION_NOT_FOUND, "Subscription not found"));
	}

	@Transactional(readOnly = true)
	public SubscriptionItem requireItem(UUID subscriptionId) {
		return itemRepository.findBySubscriptionId(subscriptionId)
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.SUBSCRIPTION_NOT_FOUND, "Subscription item not found"));
	}

	public Plan requireActivePlan(UUID planId) {
		Plan plan = requirePlan(planId);
		if (!plan.isActive()) {
			throw new ConflictException(ErrorCode.PLAN_INACTIVE, "Plan is archived");
		}
		return plan;
	}

	public Plan requirePlan(UUID planId) {
		Plan plan = planRepository.findById(planId)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PLAN_NOT_FOUND, "Plan not found"));
		return plan;
	}

	private OffsetDateTime nextPeriod(OffsetDateTime from, PlanInterval interval) {
		return switch (interval) {
			case MONTHLY -> from.plusMonths(1);
			case YEARLY -> from.plusYears(1);
		};
	}
}
