package com.chebh.billing.plan.web.dto;

import java.math.BigDecimal;

import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record PlanRequest(
		@NotBlank @Size(max = 255) String name,
		@NotBlank @Size(max = 100) @Pattern(regexp = "[A-Z0-9_-]+") String code,
		@Size(max = 2000) String description,
		@NotNull PricingModel pricingModel,
		@NotNull PlanInterval billingInterval,
		@NotNull @PositiveOrZero @Digits(integer = 19, fraction = 0) BigDecimal amountMinor,
		@NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
		@Min(0) int trialDays) {

	public void applyTo(Plan plan) {
		plan.update(name, code, description, pricingModel, billingInterval, amountMinor, currency, trialDays);
	}
}
