package com.chebh.billing.shared.security;

import java.util.UUID;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

public class CurrentTenantResolver implements CurrentTenantIdentifierResolver<UUID> {

	private static final UUID SYSTEM_TENANT_ID = new UUID(0L, 0L);

	@Override
	public UUID resolveCurrentTenantIdentifier() {
		return TenantContext.getTenantId().orElse(SYSTEM_TENANT_ID);
	}

	@Override
	public boolean validateExistingCurrentSessions() {
		return true;
	}
}
