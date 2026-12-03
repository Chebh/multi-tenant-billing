package com.chebh.billing.subscription.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record QuantityUpdateRequest(@Min(1) @Max(10000) int quantity, boolean immediateProration) {
}
