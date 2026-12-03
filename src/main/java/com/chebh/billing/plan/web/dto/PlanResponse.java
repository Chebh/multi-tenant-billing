package com.chebh.billing.plan.web.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;

public record PlanResponse(UUID id, UUID tenantId, String name, String code, String description,
		PricingModel pricingModel, PlanInterval billingInterval, BigDecimal amountMinor, String currency,
		int trialDays, boolean active, OffsetDateTime createdAt, OffsetDateTime updatedAt) {

	public static PlanResponse from(Plan plan) {
		return new PlanResponse(plan.getId(), plan.getTenantId(), plan.getName(), plan.getCode(),
				plan.getDescription(), plan.getPricingModel(), plan.getBillingInterval(), plan.getAmountMinor(),
				plan.getCurrency(), plan.getTrialDays(), plan.isActive(), plan.getCreatedAt(), plan.getUpdatedAt());
	}
}
