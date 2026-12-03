package com.chebh.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
class BillingApplicationTests {

	@Autowired
	private JdbcTemplate jdbc;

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
		assertEquals(10, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema() "
						+ "AND table_name IN ('tenants', 'plans', 'subscriptions', 'subscription_items', "
						+ "'invoices', 'invoice_lines', 'payment_attempts', 'webhook_endpoints', "
						+ "'webhook_deliveries', 'audit_logs')",
				Integer.class));
		assertEquals(9, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() "
						+ "AND ((table_name = 'tenants' AND column_name IN ('slug', 'timezone', 'currency')) "
						+ "OR (table_name = 'plans' AND column_name IN "
						+ "('code', 'description', 'trial_days', 'active', 'version', 'deleted')))",
				Integer.class));
	}

	@Test
	void rejectsSubscriptionItemsFromAnotherTenant() {
		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		UUID subscription = UUID.randomUUID();
		UUID plan = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, name, status) VALUES (?, ?, ?)", firstTenant, "First", "active");
		jdbc.update("INSERT INTO tenants (id, name, status) VALUES (?, ?, ?)", secondTenant, "Second", "active");
		jdbc.update("INSERT INTO subscriptions (id, tenant_id, status, current_period_start, current_period_end) "
				+ "VALUES (?, ?, ?, now(), now() + interval '1 month')", subscription, firstTenant, "active");
		jdbc.update("INSERT INTO plans (id, tenant_id, name, pricing_model, billing_interval, amount_minor, currency) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)", plan, secondTenant, "Plan", "flat", "monthly", 1000, "USD");

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"INSERT INTO subscription_items (id, tenant_id, subscription_id, plan_id, quantity) VALUES (?, ?, ?, ?, ?)",
				UUID.randomUUID(), firstTenant, subscription, plan, 1));
	}

	@Test
	void enforcesInvoiceNumberUniquenessPerTenant() {
		UUID tenant = UUID.randomUUID();
		jdbc.update("INSERT INTO tenants (id, name, status) VALUES (?, ?, ?)", tenant, "Tenant", "active");
		String insert = "INSERT INTO invoices (id, tenant_id, invoice_number, status, invoice_type, currency, total_minor) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)";
		jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000);
		assertThrows(DataIntegrityViolationException.class,
				() -> jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000));
	}
}
