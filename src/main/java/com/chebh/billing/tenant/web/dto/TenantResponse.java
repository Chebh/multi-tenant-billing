package com.chebh.billing.tenant.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;

public record TenantResponse(UUID id, String name, String slug, String timezone, String currency,
		TenantStatus status, OffsetDateTime createdAt, OffsetDateTime updatedAt) {

	public static TenantResponse from(Tenant tenant) {
		return new TenantResponse(tenant.getId(), tenant.getName(), tenant.getSlug(), tenant.getTimezone(),
				tenant.getCurrency(), tenant.getStatus(), tenant.getCreatedAt(), tenant.getUpdatedAt());
	}
}
