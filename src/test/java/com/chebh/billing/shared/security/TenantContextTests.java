package com.chebh.billing.shared.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class TenantContextTests {

	private final CurrentTenantResolver resolver = new CurrentTenantResolver();

	@AfterEach
	void clearContext() {
		TenantContext.clear();
	}

	@Test
	void storesTenantForHibernateAndLogging() {
		UUID tenantId = UUID.randomUUID();

		TenantContext.setTenantId(tenantId);

		assertEquals(tenantId, TenantContext.requireTenantId());
		assertEquals(tenantId, resolver.resolveCurrentTenantIdentifier());
		assertEquals(tenantId.toString(), MDC.get("tenantId"));
	}

	@Test
	void clearsTenantAfterRequest() {
		TenantContext.setTenantId(UUID.randomUUID());

		TenantContext.clear();

		assertFalse(TenantContext.getTenantId().isPresent());
		assertEquals(new UUID(0L, 0L), resolver.resolveCurrentTenantIdentifier());
		assertNull(MDC.get("tenantId"));
	}

	@Test
	void rejectsMissingTenantWhenRequired() {
		assertThrows(IllegalStateException.class, TenantContext::requireTenantId);
	}
}
