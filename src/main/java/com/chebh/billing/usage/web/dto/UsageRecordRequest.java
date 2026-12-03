package com.chebh.billing.usage.web.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record UsageRecordRequest(@Min(1) @Max(1_000_000) int quantity) {
}
