package com.chebh.billing.invoice.service;

import java.util.Locale;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.repository.TenantRepository;

@Service
public class InvoiceNumberService {

	private static final String NEXT_NUMBER_SQL = """
			INSERT INTO tenant_invoice_counters (tenant_id, next_value)
			VALUES (?, 2)
			ON CONFLICT (tenant_id)
			DO UPDATE SET next_value = tenant_invoice_counters.next_value + 1
			RETURNING next_value - 1
			""";

	private final JdbcTemplate jdbcTemplate;
	private final TenantRepository tenantRepository;

	public InvoiceNumberService(JdbcTemplate jdbcTemplate, TenantRepository tenantRepository) {
		this.jdbcTemplate = jdbcTemplate;
		this.tenantRepository = tenantRepository;
	}

	public String nextNumber() {
		UUID tenantId = TenantContext.requireTenantId();
		Long number = jdbcTemplate.queryForObject(NEXT_NUMBER_SQL, Long.class, tenantId);
		Tenant tenant = tenantRepository.findById(tenantId)
				.orElseThrow(() -> new IllegalStateException("Current tenant does not exist"));
		return String.format(Locale.ROOT, "INV-%s-%06d", tenant.getSlug().toUpperCase(Locale.ROOT), number);
	}
}
