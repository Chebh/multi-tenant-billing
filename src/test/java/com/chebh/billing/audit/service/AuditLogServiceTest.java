package com.chebh.billing.audit.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import com.chebh.billing.audit.domain.AuditLog;
import com.chebh.billing.shared.security.TenantContext;

class AuditLogServiceTest {

	private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
	private final AuditLogService service = new AuditLogService(jdbcTemplate);

	@AfterEach
	void clearTenantContext() {
		TenantContext.clear();
	}

	@Test
	void recordsTenantScopedActionWithoutPayloadDetails() {
		UUID tenantId = UUID.randomUUID();
		UUID subscriptionId = UUID.randomUUID();
		TenantContext.setTenantId(tenantId);

		AuditLog log = service.record("subscription.paused", "subscription", subscriptionId);

		ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
		verify(jdbcTemplate).update(contains("INSERT INTO audit_logs"), arguments.capture());
		assertEquals(tenantId, arguments.getValue()[1]);
		assertEquals(subscriptionId, arguments.getValue()[4]);
		assertNull(arguments.getValue()[5]);
		assertEquals(tenantId, log.tenantId());
		assertEquals(subscriptionId, log.entityId());
		assertEquals("subscription.paused", log.action());
	}
}
