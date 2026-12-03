package com.chebh.billing.tenant.web.dto;

import com.chebh.billing.tenant.domain.TenantStatus;

import jakarta.validation.constraints.NotNull;

public record TenantStatusUpdateRequest(@NotNull TenantStatus status) {
}
