package com.chebh.billing.subscription.web.dto;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record ChangePlanRequest(
		@NotNull UUID planId,
		@Min(1) @Max(10000) int quantity,
		boolean immediateProration) {
}
