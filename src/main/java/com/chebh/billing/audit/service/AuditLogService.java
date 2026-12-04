package com.chebh.billing.audit.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.domain.AuditLog;
import com.chebh.billing.shared.security.TenantContext;

@Service
public class AuditLogService {

	private final JdbcTemplate jdbcTemplate;

	public AuditLogService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Transactional
	public AuditLog record(String action, String entityType, UUID entityId) {
		return recordForTenant(TenantContext.requireTenantId(), action, entityType, entityId);
	}

	@Transactional
	public AuditLog recordForTenant(UUID tenantId, String action, String entityType, UUID entityId) {
		jdbcTemplate.queryForObject("SELECT set_config('app.tenant_id', ?, true)", String.class,
				tenantId.toString());
		UUID id = UUID.randomUUID();
		OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);
		jdbcTemplate.update("""
				INSERT INTO audit_logs (id, tenant_id, action, entity_type, entity_id, details)
				VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
				""", id, tenantId, action, entityType, entityId, (Object) null);
		return new AuditLog(id, tenantId, action, entityType, entityId, createdAt);
	}
}
