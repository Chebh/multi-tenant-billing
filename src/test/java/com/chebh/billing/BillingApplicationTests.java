package com.chebh.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.shared.security.TenantContext;

@SpringBootTest
@Transactional
@Testcontainers
@EnabledIfSystemProperty(named = "billing.integration", matches = "true")
class BillingApplicationTests {

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
			.withStartupTimeout(Duration.ofMinutes(10));

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
		registry.add("billing.security.jwt.secret", () -> Base64.getEncoder().encodeToString(
				"01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8)));
		registry.add("billing.security.jwt.issuer", () -> "https://billing.test/");
		registry.add("billing.security.jwt.audience", () -> "billing-test");
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private PlanRepository planRepository;

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void tenantDiscriminatorHidesAnotherTenantsPlan() {
		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		insertTenant(firstTenant, "first");
		insertTenant(secondTenant, "second");

		UUID planId;
		try {
			TenantContext.setTenantId(firstTenant);
			planId = transactionTemplate.execute(status -> planRepository.saveAndFlush(
					new Plan("Private plan", "PRIVATE", null, PricingModel.FLAT,
							PlanInterval.MONTHLY, 1000, "USD", 0)).getId());
		} finally {
			TenantContext.clear();
		}

		try {
			TenantContext.setTenantId(secondTenant);
			boolean visible = transactionTemplate.execute(
					status -> planRepository.findById(planId).isPresent());
			assertFalse(visible);
		} finally {
			TenantContext.clear();
		}
	}

	@Test
	void migratesSchema() {
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '2' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '3' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '4' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '5' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '6' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '7' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '8' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '9' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '10' AND success",
				Integer.class));
		assertEquals(12, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema() "
						+ "AND table_name IN ('tenants', 'plans', 'subscriptions', 'subscription_items', "
						+ "'invoices', 'invoice_lines', 'payment_attempts', 'webhook_endpoints', "
						+ "'webhook_deliveries', 'audit_logs', 'idempotency_records', "
						+ "'tenant_provisioning_idempotency')",
				Integer.class));
		assertEquals(11, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() "
						+ "AND ((table_name = 'tenants' AND column_name IN ('slug', 'timezone', 'currency')) "
						+ "OR (table_name = 'plans' AND column_name IN "
						+ "('code', 'description', 'trial_days', 'active', 'version', 'deleted')) "
						+ "OR (table_name = 'subscriptions' AND column_name = 'pending_proration_minor') "
						+ "OR (table_name = 'idempotency_records' AND column_name = 'related_resource_id'))",
				Integer.class));
	}

	@Test
	void rejectsSubscriptionItemsFromAnotherTenant() {
		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		UUID subscription = UUID.randomUUID();
		UUID plan = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)", firstTenant, "First", "first", "active");
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)", secondTenant, "Second", "second", "active");
		jdbc.update("INSERT INTO subscriptions (id, tenant_id, status, current_period_start, current_period_end) "
				+ "VALUES (?, ?, ?, now(), now() + interval '1 month')", subscription, firstTenant, "active");
		jdbc.update("INSERT INTO plans 		(id, tenant_id, name, code, pricing_model, billing_interval, amount_minor, currency) "
						+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", plan, secondTenant, "Plan", "PLAN", "flat", "monthly", 1000, "USD");

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"INSERT INTO subscription_items (id, tenant_id, subscription_id, plan_id, quantity) VALUES (?, ?, ?, ?, ?)",
				UUID.randomUUID(), firstTenant, subscription, plan, 1));
	}

	@Test
	void enforcesInvoiceNumberUniquenessPerTenant() {
		UUID tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)", tenant, "Tenant", "tenant", "active");
		String insert = "INSERT INTO invoices (id, tenant_id, invoice_number, status, invoice_type, currency, total_minor) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)";
		jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000);
		assertThrows(DataIntegrityViolationException.class,
				() -> jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000));
	}

	private void insertTenant(UUID id, String slug) {
		jdbc.update("INSERT INTO tenants (id, name, status, slug, timezone, currency) "
				+ "VALUES (?, ?, ?, ?, ?, ?)", id, slug, "active", slug, "UTC", "USD");
	}
}
