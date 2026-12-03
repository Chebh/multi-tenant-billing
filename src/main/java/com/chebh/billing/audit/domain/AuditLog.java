package com.chebh.billing.audit.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AuditLog(UUID id, UUID tenantId, String action, String entityType,
		UUID entityId, OffsetDateTime createdAt) {
}
