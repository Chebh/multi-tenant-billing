package com.chebh.billing.shared.security;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;

public class TenantContext {

	private static final String TENANT_ID_MDC_KEY = "tenantId";
	private static final ThreadLocal<UUID> CURRENT_TENANT = new ThreadLocal<>();

	private TenantContext() {
	}

	public static void setTenantId(UUID tenantId) {
		if (tenantId == null) {
			throw new IllegalArgumentException("tenantId must not be null");
		}
		CURRENT_TENANT.set(tenantId);
		MDC.put(TENANT_ID_MDC_KEY, tenantId.toString());
	}

	public static Optional<UUID> getTenantId() {
		return Optional.ofNullable(CURRENT_TENANT.get());
	}

	public static UUID requireTenantId() {
		return getTenantId().orElseThrow(() -> new IllegalStateException("No tenant is set for this request"));
	}

	public static void clear() {
		CURRENT_TENANT.remove();
		MDC.remove(TENANT_ID_MDC_KEY);
	}
}
