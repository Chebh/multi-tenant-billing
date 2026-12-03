package com.chebh.billing.subscription.web.dto;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record SubscriptionCreateRequest(
		@NotNull UUID planId,
		@Min(1) @Max(10000) int quantity,
		@Min(0) @Max(365) Integer trialDays,
		@DecimalMin("0.00") @DecimalMax("100.00") @Digits(integer = 3, fraction = 2)
		BigDecimal taxPercentage) {
}
