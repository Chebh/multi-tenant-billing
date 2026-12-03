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

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;

@Service
public class TenantProvisioningIdempotencyService {

	private final JdbcTemplate jdbcTemplate;
	private final ObjectMapper objectMapper;

	public TenantProvisioningIdempotencyService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.objectMapper = objectMapper;
	}

	public record Reservation(UUID tenantId, String responseBody) {
	}

	@Transactional
	public Optional<Reservation> reserveOrLoad(String key, String actor, String request) {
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
				SELECT request_hash, tenant_id, response_body
				FROM tenant_provisioning_idempotency
				WHERE actor_hash = ? AND idempotency_key = ?
				""", (result, row) -> {
			String previousHash = result.getString("request_hash").trim();
			if (!MessageDigest.isEqual(previousHash.getBytes(StandardCharsets.US_ASCII),
					requestHash.getBytes(StandardCharsets.US_ASCII))) {
				throw new ConflictException(ErrorCode.IDEMPOTENCY_KEY_REUSED,
						"Idempotency-Key was already used with a different request");
			}
			UUID tenantId = result.getObject("tenant_id", UUID.class);
			return tenantId == null ? Optional.empty()
					: Optional.of(new Reservation(tenantId, result.getString("response_body")));
		}, actorHash, normalizedKey);
	}

	public <T> T originalResponse(Reservation reservation, Class<T> responseType) {
		if (reservation.responseBody() == null) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"The original response is unavailable for this idempotency key");
		}
		return objectMapper.readerFor(responseType)
				.without(DateTimeFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
				.readValue(reservation.responseBody());
	}

	@Transactional
	public void complete(String key, String actor, UUID tenantId, Object response) {
		String normalizedKey = normalizeKey(key);
		String actorHash = sha256(requireActor(actor));
		int updated = jdbcTemplate.update("""
				UPDATE tenant_provisioning_idempotency
				SET tenant_id = ?, response_body = ?, updated_at = now()
				WHERE actor_hash = ? AND idempotency_key = ? AND tenant_id IS NULL
				""", tenantId, objectMapper.writeValueAsString(response), actorHash, normalizedKey);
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
