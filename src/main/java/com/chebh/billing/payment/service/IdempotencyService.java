package com.chebh.billing.payment.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.security.TenantContext;

@Service
public class IdempotencyService {

	public record Reservation(UUID resourceId, UUID relatedResourceId) {
	}

	private final JdbcTemplate jdbcTemplate;

	public IdempotencyService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	public String normalizeKey(String key) {
		if (key == null) {
			return null;
		}
		String normalized = key.trim();
		if (normalized.isEmpty() || normalized.length() > 255) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key must be non-blank and 255 characters or fewer");
		}
		return normalized;
	}

	@Transactional
	public Optional<Reservation> reserveOrLoad(String key, String operation, String request) {
		String hash = sha256(request);
		UUID tenantId = TenantContext.requireTenantId();
		jdbcTemplate.update("""
				INSERT INTO idempotency_records
					(id, tenant_id, operation, idempotency_key, request_hash)
				VALUES (?, ?, ?, ?, ?)
				ON CONFLICT (tenant_id, operation, idempotency_key) DO NOTHING
				""", UUID.randomUUID(), tenantId, operation, key, hash);

		return jdbcTemplate.queryForObject("""
				SELECT request_hash, resource_id, related_resource_id
				FROM idempotency_records
				WHERE tenant_id = ? AND operation = ? AND idempotency_key = ?
				""", (result, row) -> {
			String previousHash = result.getString("request_hash").trim();
			if (!MessageDigest.isEqual(previousHash.getBytes(StandardCharsets.US_ASCII),
					hash.getBytes(StandardCharsets.US_ASCII))) {
				throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
						"Idempotency-Key was already used with a different request");
			}
			UUID resourceId = result.getObject("resource_id", UUID.class);
			return resourceId == null
					? Optional.empty()
					: Optional.of(new Reservation(resourceId,
							result.getObject("related_resource_id", UUID.class)));
		}, tenantId, operation, key);
	}

	@Transactional
	public void complete(String key, String operation, UUID resourceId) {
		complete(key, operation, resourceId, null);
	}

	@Transactional
	public void complete(String key, String operation, UUID resourceId, UUID relatedResourceId) {
		UUID tenantId = TenantContext.requireTenantId();
		jdbcTemplate.update("""
				UPDATE idempotency_records
				SET resource_id = ?, related_resource_id = ?, updated_at = now()
				WHERE tenant_id = ? AND operation = ? AND idempotency_key = ?
				""", resourceId, relatedResourceId, tenantId, operation, key);
	}

	private String sha256(String value) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
					.digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is unavailable", exception);
		}
	}
}
