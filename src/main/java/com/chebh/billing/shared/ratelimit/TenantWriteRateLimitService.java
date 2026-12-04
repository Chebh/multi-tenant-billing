package com.chebh.billing.shared.ratelimit;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.security.TenantContext;

@Service
public class TenantWriteRateLimitService {

	public static final int REQUEST_LIMIT = 100;

	private static final String LOCK_TENANT_SQL = """
			SELECT pg_advisory_xact_lock(hashtextextended(?::text, 0))
			""";

	private static final String DELETE_EXPIRED_REQUESTS_SQL = """
			DELETE FROM tenant_write_rate_limit_events
			WHERE tenant_id = ?
				AND recorded_at <= statement_timestamp() - INTERVAL '1 minute'
			""";

	private static final String COUNT_REQUESTS_SQL = """
			SELECT COUNT(*) AS request_count,
				COALESCE(
					GREATEST(1, CEIL(EXTRACT(EPOCH FROM
						(MIN(recorded_at) + INTERVAL '1 minute' - statement_timestamp())))::integer),
					60
				) AS retry_after_seconds
			FROM tenant_write_rate_limit_events
			WHERE tenant_id = ?
			""";

	private static final String RECORD_REQUEST_SQL = """
			INSERT INTO tenant_write_rate_limit_events (tenant_id)
			VALUES (?)
			""";

	private final JdbcTemplate jdbcTemplate;

	public TenantWriteRateLimitService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Transactional
	public RateLimitResult recordWrite() {
		UUID tenantId = TenantContext.requireTenantId();
		jdbcTemplate.query(LOCK_TENANT_SQL, (RowCallbackHandler) resultSet -> { }, tenantId.toString());
		jdbcTemplate.update(DELETE_EXPIRED_REQUESTS_SQL, tenantId);
		RateLimitResult current = jdbcTemplate.queryForObject(COUNT_REQUESTS_SQL,
				(result, rowNumber) -> new RateLimitResult(
						result.getInt("request_count"), result.getInt("retry_after_seconds")),
				tenantId);
		RateLimitResult next = new RateLimitResult(current.requestCount() + 1, current.retryAfterSeconds());
		if (!next.isAllowed()) {
			return next;
		}

		jdbcTemplate.update(RECORD_REQUEST_SQL, tenantId);
		return next;
	}

	public record RateLimitResult(int requestCount, int retryAfterSeconds) {

		public boolean isAllowed() {
			return requestCount <= REQUEST_LIMIT;
		}
	}
}
