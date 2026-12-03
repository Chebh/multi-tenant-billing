package com.chebh.billing.usage.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionItemRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.usage.domain.UsageRecord;
import com.chebh.billing.usage.repository.UsageRecordRepository;
import com.chebh.billing.usage.web.dto.UsageRecordRequest;
import com.chebh.billing.usage.web.dto.UsageRecordResponse;

@Service
public class UsageService {

	private static final String OPERATION = "usage_record";

	private final UsageRecordRepository usageRecordRepository;
	private final SubscriptionRepository subscriptionRepository;
	private final SubscriptionItemRepository itemRepository;
	private final PlanRepository planRepository;
	private final TenantService tenantService;
	private final IdempotencyService idempotencyService;
	private final AuditLogService auditLogService;

	public UsageService(UsageRecordRepository usageRecordRepository,
			SubscriptionRepository subscriptionRepository,
			SubscriptionItemRepository itemRepository,
			PlanRepository planRepository,
			TenantService tenantService,
			IdempotencyService idempotencyService,
			AuditLogService auditLogService) {
		this.usageRecordRepository = usageRecordRepository;
		this.subscriptionRepository = subscriptionRepository;
		this.itemRepository = itemRepository;
		this.planRepository = planRepository;
		this.tenantService = tenantService;
		this.idempotencyService = idempotencyService;
		this.auditLogService = auditLogService;
	}

	@Transactional
	public UsageRecordResponse record(UUID subscriptionId, UsageRecordRequest request, String idempotencyKey) {
		String key = idempotencyService.normalizeKey(idempotencyKey);
		if (key == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key is required when recording usage");
		}

		var existing = idempotencyService.reserveOrLoad(
				key, OPERATION, subscriptionId + ":" + request.quantity());
		if (existing.isPresent()) {
			return UsageRecordResponse.from(usageRecordRepository.findById(existing.get().resourceId())
					.orElseThrow(() -> new IllegalStateException(
							"Idempotency record references a missing usage record")));
		}

		UUID tenantId = TenantContext.requireTenantId();
		tenantService.requireActive(tenantId);
		Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.SUBSCRIPTION_NOT_FOUND, "Subscription not found"));
		if (subscription.getStatus() != SubscriptionStatus.ACTIVE
				&& subscription.getStatus() != SubscriptionStatus.TRIALING) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Usage can only be recorded for active or trialing subscriptions");
		}

		SubscriptionItem item = itemRepository.findBySubscriptionId(subscriptionId)
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.SUBSCRIPTION_NOT_FOUND, "Subscription item not found"));
		var plan = planRepository.findById(item.getPlanId())
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PLAN_NOT_FOUND, "Plan not found"));
		if (plan.getPricingModel() != PricingModel.USAGE) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Usage records can only be added to usage-based subscriptions");
		}

		OffsetDateTime occurredAt = OffsetDateTime.now(ZoneOffset.UTC);
		if (occurredAt.isBefore(subscription.getCurrentPeriodStart())
				|| !occurredAt.isBefore(subscription.getCurrentPeriodEnd())) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Usage must be recorded within the current billing period");
		}
		UsageRecord record = usageRecordRepository.saveAndFlush(
				new UsageRecord(subscriptionId, request.quantity(), occurredAt, key));
		auditLogService.record("usage.recorded", "usage_record", record.getId());
		idempotencyService.complete(key, OPERATION, record.getId());
		return UsageRecordResponse.from(record);
	}
}
