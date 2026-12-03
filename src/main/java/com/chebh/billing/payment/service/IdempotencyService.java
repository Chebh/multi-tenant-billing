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

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;

import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.security.TenantContext;

@Service
public class IdempotencyService {

	public record Reservation(UUID resourceId, UUID relatedResourceId, String responseBody) {
	}

	private final JdbcTemplate jdbcTemplate;
	private final ObjectMapper objectMapper;

	public IdempotencyService(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
		this.jdbcTemplate = jdbcTemplate;
		this.objectMapper = objectMapper;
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
				SELECT request_hash, resource_id, related_resource_id, response_body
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
							result.getObject("related_resource_id", UUID.class),
							result.getString("response_body")));
		}, tenantId, operation, key);
	}

	@Transactional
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
	public void complete(String key, String operation, UUID resourceId, UUID relatedResourceId, Object response) {
		UUID tenantId = TenantContext.requireTenantId();
		int updated = jdbcTemplate.update("""
				UPDATE idempotency_records
				SET resource_id = ?, related_resource_id = ?, response_body = ?, updated_at = now()
				WHERE tenant_id = ? AND operation = ? AND idempotency_key = ? AND resource_id IS NULL
				""", resourceId, relatedResourceId, objectMapper.writeValueAsString(response), tenantId, operation, key);
		if (updated != 1) {
			throw new IllegalStateException("Idempotency reservation was not completed");
		}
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
