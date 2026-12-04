package com.chebh.billing.shared.ratelimit;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.security.TenantContext;

@Service
public class TenantWriteRateLimitService {

	public static final int REQUEST_LIMIT = 100;

	private static final String DELETE_EXPIRED_WINDOWS_SQL = """
			DELETE FROM tenant_write_rate_limits
			WHERE tenant_id = ?
				AND window_start < date_bin(INTERVAL '1 minute', statement_timestamp(), TIMESTAMPTZ 'epoch')
					- INTERVAL '1 minute'
			""";

	private static final String RECORD_REQUEST_SQL = """
			INSERT INTO tenant_write_rate_limits (tenant_id, window_start, request_count)
			VALUES (?, date_bin(INTERVAL '1 minute', statement_timestamp(), TIMESTAMPTZ 'epoch'), 1)
			ON CONFLICT (tenant_id, window_start)
			DO UPDATE SET request_count = tenant_write_rate_limits.request_count + 1
			RETURNING request_count,
				GREATEST(1, CEIL(EXTRACT(EPOCH FROM
					(window_start + INTERVAL '1 minute' - statement_timestamp())))::integer)
					AS retry_after_seconds
			""";

	private final JdbcTemplate jdbcTemplate;

	public TenantWriteRateLimitService(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Transactional
	public RateLimitResult recordWrite() {
		UUID tenantId = TenantContext.requireTenantId();
		jdbcTemplate.update(DELETE_EXPIRED_WINDOWS_SQL, tenantId);
		return jdbcTemplate.queryForObject(RECORD_REQUEST_SQL,
				(result, rowNumber) -> new RateLimitResult(
						result.getInt("request_count"), result.getInt("retry_after_seconds")),
				tenantId);
	}

	public record RateLimitResult(int requestCount, int retryAfterSeconds) {

		public boolean isAllowed() {
			return requestCount <= REQUEST_LIMIT;
		}
	}
}
