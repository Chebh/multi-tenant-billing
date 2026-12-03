package com.chebh.billing.tenant.service;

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

@Service
public class TenantProvisioningIdempotencyService {

	private final JdbcTemplate jdbcTemplate;

	public TenantProvisioningIdempotencyService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Transactional
	public Optional<UUID> reserveOrLoad(String key, String actor, String request) {
		String normalizedKey = normalizeKey(key);
		String actorHash = sha256(requireActor(actor));
		String requestHash = sha256(request);
		jdbcTemplate.update("""
				INSERT INTO tenant_provisioning_idempotency
					(id, actor_hash, idempotency_key, request_hash)
				VALUES (?, ?, ?, ?)
				ON CONFLICT (actor_hash, idempotency_key) DO NOTHING
				""", UUID.randomUUID(), actorHash, normalizedKey, requestHash);

		return jdbcTemplate.queryForObject("""
				SELECT request_hash, tenant_id
				FROM tenant_provisioning_idempotency
				WHERE actor_hash = ? AND idempotency_key = ?
				""", (result, row) -> {
			String previousHash = result.getString("request_hash").trim();
			if (!MessageDigest.isEqual(previousHash.getBytes(StandardCharsets.US_ASCII),
					requestHash.getBytes(StandardCharsets.US_ASCII))) {
				throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
						"Idempotency-Key was already used with a different request");
			}
			return Optional.ofNullable(result.getObject("tenant_id", UUID.class));
		}, actorHash, normalizedKey);
	}

	@Transactional
	public void complete(String key, String actor, UUID tenantId) {
		String normalizedKey = normalizeKey(key);
		String actorHash = sha256(requireActor(actor));
		int updated = jdbcTemplate.update("""
				UPDATE tenant_provisioning_idempotency
				SET tenant_id = ?, updated_at = now()
				WHERE actor_hash = ? AND idempotency_key = ? AND tenant_id IS NULL
				""", tenantId, actorHash, normalizedKey);
		if (updated != 1) {
			throw new IllegalStateException("Tenant provisioning idempotency reservation was not completed");
		}
	}

	private String normalizeKey(String key) {
		if (key == null || key.isBlank() || key.trim().length() > 255) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key must be non-blank and 255 characters or fewer");
		}
		return key.trim();
	}

	private String requireActor(String actor) {
		if (actor == null || actor.isBlank()) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"An authenticated admin subject is required for tenant provisioning idempotency");
		}
		return actor;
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
