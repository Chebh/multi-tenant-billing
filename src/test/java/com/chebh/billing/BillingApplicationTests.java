package com.chebh.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import io.micrometer.core.instrument.MeterRegistry;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.repository.WebhookEndpointRepository;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.billing.job.RenewalJob;
import com.chebh.billing.billing.service.RenewalService;
import com.chebh.billing.dunning.service.DunningService;
import com.chebh.billing.shared.observability.BillingAlertService;
import com.chebh.billing.webhook.service.OutboxDispatcher;
import com.chebh.billing.webhook.service.WebhookSecretCipher;
import com.chebh.billing.webhook.service.WebhookSecretEncryptionRunner;
import com.chebh.billing.webhook.service.WebhookDeliveryService;
import com.chebh.billing.webhook.service.WebhookSigner;
import com.chebh.billing.webhook.service.WebhookUrlValidator;
import com.chebh.billing.webhook.repository.WebhookDeliveryRepository;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@EnabledIfSystemProperty(named = "billing.integration", matches = "true")
class BillingApplicationTests {

	private static final String EXTERNAL_DATABASE_URL = System.getProperty("billing.integration.database-url");
	private static final String TEST_DATABASE_USER = "billing_app";
	private static final String TEST_DATABASE_PASSWORD = UUID.randomUUID().toString();
	private static final String TEST_JWT_SECRET = Base64.getEncoder().encodeToString(
			"01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));
	private static final String TEST_WEBHOOK_ENCRYPTION_KEY = Base64.getEncoder().encodeToString(
			"abcdefghijklmnopqrstuvwx12345678".getBytes(StandardCharsets.UTF_8));
	private static final String ROTATED_WEBHOOK_ENCRYPTION_KEY = Base64.getEncoder().encodeToString(
			"fedcba9876543210FEDCBA9876543210".getBytes(StandardCharsets.UTF_8));
	private static final KeyPair JWT_KEY_PAIR = generateJwtKeyPair();
	private static final HttpServer JWKS_SERVER = startJwksServer();
	private static final PostgreSQLContainer<?> POSTGRES = EXTERNAL_DATABASE_URL == null
			? new PostgreSQLContainer<>("postgres:16-alpine").withStartupTimeout(Duration.ofMinutes(10))
			: null;

	static {
		if (POSTGRES != null) {
			POSTGRES.start();
			configureTestDatabaseRole();
		}
	}

	private static void configureTestDatabaseRole() {
		try (Connection connection = DriverManager.getConnection(
				POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE ROLE " + TEST_DATABASE_USER
					+ " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS"
					+ " PASSWORD '" + TEST_DATABASE_PASSWORD + "'");
			statement.execute("GRANT CONNECT ON DATABASE \"" + POSTGRES.getDatabaseName()
					+ "\" TO " + TEST_DATABASE_USER);
			statement.execute("GRANT USAGE, CREATE ON SCHEMA public TO " + TEST_DATABASE_USER);
			statement.execute("GRANT CREATE ON DATABASE \"" + POSTGRES.getDatabaseName()
					+ "\" TO " + TEST_DATABASE_USER);
		} catch (SQLException exception) {
			POSTGRES.stop();
			throw new ExceptionInInitializerError(exception);
		}
	}

	@AfterAll
	static void stopPostgres() {
		JWKS_SERVER.stop(0);
		if (POSTGRES != null) {
			POSTGRES.stop();
		}
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", BillingApplicationTests::databaseUrl);
		registry.add("spring.datasource.username", BillingApplicationTests::databaseUsername);
		registry.add("spring.datasource.password", BillingApplicationTests::databasePassword);
		registry.add("billing.security.jwt.jwk-set-uri", BillingApplicationTests::jwksUri);
		registry.add("billing.security.jwt.secret", () -> TEST_JWT_SECRET);
		registry.add("billing.security.jwt.issuer", () -> "https://billing.test/");
		registry.add("billing.security.jwt.audience", () -> "billing-test");
		registry.add("billing.webhook.encryption-key", () -> TEST_WEBHOOK_ENCRYPTION_KEY);
		registry.add("billing.renewal.cron", () -> "-");
		registry.add("billing.dunning.cron", () -> "-");
		registry.add("billing.webhook.retry-cron", () -> "-");
		registry.add("billing.alerts.cron", () -> "-");
		registry.add("billing.trial-ending.cron", () -> "-");
	}

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private PlanRepository planRepository;

	@Autowired
	private SubscriptionRepository subscriptionRepository;

	@Autowired
	private InvoiceRepository invoiceRepository;

	@Autowired
	private WebhookEndpointRepository webhookEndpointRepository;

	@Autowired
	private WebhookDeliveryRepository webhookDeliveryRepository;

	@Autowired
	private WebhookSigner webhookSigner;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private RenewalJob renewalJob;

	@Autowired
	private RenewalService renewalService;

	@Autowired
	private DunningService dunningService;

	@Autowired
	private MeterRegistry meterRegistry;

	@Autowired
	private BillingAlertService billingAlertService;

	@Autowired
	private OutboxDispatcher outboxDispatcher;

	@Autowired
	private WebhookSecretCipher webhookSecretCipher;

	@Autowired
	private WebhookSecretEncryptionRunner webhookSecretEncryptionRunner;

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void tenantDiscriminatorHidesAnotherTenantsPlan() {
		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		insertTenant(firstTenant, "discriminator-first-" + suffix);
		insertTenant(secondTenant, "discriminator-second-" + suffix);

		UUID planId;
		try {
			TenantContext.setTenantId(firstTenant);
			planId = transactionTemplate.execute(status -> planRepository.saveAndFlush(
					new Plan("Private plan", "PRIVATE", null, PricingModel.FLAT,
							PlanInterval.MONTHLY, BigDecimal.valueOf(1000), "USD", 0)).getId());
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
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '11' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '12' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '13' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '14' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '15' AND success",
				Integer.class));
		assertEquals(14, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.tables WHERE table_schema = current_schema() "
						+ "AND table_name IN ('tenants', 'plans', 'subscriptions', 'subscription_items', "
						+ "'invoices', 'invoice_lines', 'payment_attempts', 'webhook_endpoints', "
						+ "'webhook_deliveries', 'audit_logs', 'idempotency_records', "
						+ "'tenant_provisioning_idempotency', 'outbox_events', 'usage_records')",
				Integer.class));
		assertEquals(14, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() "
						+ "AND ((table_name = 'tenants' AND column_name IN ('slug', 'timezone', 'currency')) "
						+ "OR (table_name = 'plans' AND column_name IN "
						+ "('code', 'description', 'trial_days', 'active', 'version', 'deleted')) "
						+ "OR (table_name = 'subscriptions' AND column_name = 'pending_proration_minor') "
						+ "OR (table_name = 'idempotency_records' AND column_name = 'related_resource_id') "
						+ "OR (table_name = 'webhook_deliveries' AND column_name = 'source_event_id') "
						+ "OR (table_name = 'usage_records' AND column_name IN ('quantity', 'invoice_id')))",
				Integer.class));
		assertEquals(7, jdbc.queryForObject(
				"SELECT count(*) FROM information_schema.columns WHERE table_schema = current_schema() "
						+ "AND data_type = 'numeric' AND numeric_precision = 19 AND numeric_scale = 0 "
						+ "AND ((table_name IN ('plans', 'invoice_lines', 'payment_attempts') AND column_name = 'amount_minor') "
						+ "OR (table_name = 'subscriptions' AND column_name = 'pending_proration_minor') "
						+ "OR (table_name = 'invoices' AND column_name IN ('subtotal_minor', 'tax_minor', 'total_minor')))",
				Integer.class));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void rowLevelSecurityRestrictsNativeQueriesWithoutTenantPredicates() {
		assertFalse(jdbc.queryForObject(
				"SELECT rolsuper OR rolbypassrls FROM pg_roles WHERE rolname = current_user",
				Boolean.class));

		List<String> tenantTables = List.of(
				"plans", "subscriptions", "subscription_items", "invoices", "invoice_lines",
				"payment_attempts", "webhook_endpoints", "webhook_deliveries", "audit_logs",
				"tenant_invoice_counters", "idempotency_records", "outbox_events", "usage_records",
				"tenant_write_rate_limit_events");
		for (String table : tenantTables) {
			assertTrue(jdbc.queryForObject(
					"SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = to_regclass(?)",
					Boolean.class, "public." + table), "RLS must be enabled and forced for " + table);
		}

		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		insertTenant(firstTenant, "rls-first-" + suffix);
		insertTenant(secondTenant, "rls-second-" + suffix);
		UUID firstPlan = withTenant(firstTenant, () -> planRepository.saveAndFlush(
				new Plan("First private plan", "RLS_FIRST", null, PricingModel.FLAT,
						PlanInterval.MONTHLY, BigDecimal.valueOf(1000), "USD", 0)).getId());
		UUID secondPlan = withTenant(secondTenant, () -> planRepository.saveAndFlush(
				new Plan("Second private plan", "RLS_SECOND", null, PricingModel.FLAT,
						PlanInterval.MONTHLY, BigDecimal.valueOf(2000), "USD", 0)).getId());

		assertEquals(List.of(firstPlan), withTenant(firstTenant,
				() -> jdbc.query("SELECT id FROM plans ORDER BY code",
						(result, row) -> result.getObject(1, UUID.class))));
		assertEquals(List.of(secondPlan), withTenant(secondTenant,
				() -> jdbc.query("SELECT id FROM plans ORDER BY code",
						(result, row) -> result.getObject(1, UUID.class))));
		assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM plans", Integer.class));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void servesInvoiceFromRestoredBackup() throws Exception {
		String invoiceId = System.getProperty("billing.restore.invoice-id");
		String tenantId = System.getProperty("billing.restore.tenant-id");
		Assumptions.assumeTrue(invoiceId != null && tenantId != null,
				"Restore drill invoice and tenant IDs were not configured");
		UUID tenant = UUID.fromString(tenantId);
		UUID invoice = UUID.fromString(invoiceId);
		assertTrue(withTenant(tenant, () -> jdbc.queryForObject(
				"SELECT EXISTS (SELECT 1 FROM invoices WHERE id = ? AND tenant_id = ?)",
				Boolean.class, invoice, tenant)), "Restored invoice missing from " + databaseUrl());
		MvcResult result = mockMvc.perform(get("/api/v1/invoices/{id}", invoice)
				.with(tenantJwt(tenant))
				.header("X-Tenant-ID", tenant)).andReturn();
		assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
		assertEquals(invoiceId, objectMapper.readTree(result.getResponse().getContentAsString()).path("id").asString());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void upgradesExistingMoneyWithoutChangingValues() {
		Flyway.configure().dataSource(databaseUrl(), databaseUsername(), databasePassword())
				.schemas("upgrade_v13").target("13").load().migrate();
		UUID tenant = UUID.randomUUID();
		UUID plan = UUID.randomUUID();
		UUID subscription = UUID.randomUUID();
		UUID invoice = UUID.randomUUID();
		jdbc.update("INSERT INTO upgrade_v13.tenants (id, name, slug, status) VALUES (?, 'Upgrade', 'upgrade', 'active')", tenant);
		jdbc.update("INSERT INTO upgrade_v13.plans (id, tenant_id, name, code, pricing_model, billing_interval, amount_minor, currency) "
				+ "VALUES (?, ?, 'Plan', 'UPGRADE', 'flat', 'monthly', 1234567, 'USD')", plan, tenant);
		jdbc.update("INSERT INTO upgrade_v13.subscriptions (id, tenant_id, status, current_period_start, current_period_end, pending_proration_minor) "
				+ "VALUES (?, ?, 'active', now(), now() + interval '1 month', -125)", subscription, tenant);
		jdbc.update("INSERT INTO upgrade_v13.invoices (id, tenant_id, subscription_id, invoice_number, status, invoice_type, currency, subtotal_minor, tax_minor, total_minor) "
				+ "VALUES (?, ?, ?, 'UPGRADE-1', 'open', 'regular', 'USD', 1234567, 250, 1234817)", invoice, tenant, subscription);
		jdbc.update("INSERT INTO upgrade_v13.invoice_lines (id, tenant_id, invoice_id, description, quantity, amount_minor) "
				+ "VALUES (?, ?, ?, 'Credit', 1, -125)", UUID.randomUUID(), tenant, invoice);
		jdbc.update("INSERT INTO upgrade_v13.payment_attempts (id, tenant_id, invoice_id, status, amount_minor, currency) "
				+ "VALUES (?, ?, ?, 'failed', 1234817, 'USD')", UUID.randomUUID(), tenant, invoice);
		Flyway.configure().dataSource(databaseUrl(), databaseUsername(), databasePassword())
				.schemas("upgrade_v13").target("14").load().migrate();
		assertEquals(new BigDecimal("1234567"), jdbc.queryForObject("SELECT amount_minor FROM upgrade_v13.plans WHERE id = ?", BigDecimal.class, plan));
		assertEquals(new BigDecimal("-125"), jdbc.queryForObject("SELECT pending_proration_minor FROM upgrade_v13.subscriptions WHERE id = ?", BigDecimal.class, subscription));
		assertEquals(new BigDecimal("1234567"), jdbc.queryForObject("SELECT subtotal_minor FROM upgrade_v13.invoices WHERE id = ?", BigDecimal.class, invoice));
		assertEquals(new BigDecimal("250"), jdbc.queryForObject("SELECT tax_minor FROM upgrade_v13.invoices WHERE id = ?", BigDecimal.class, invoice));
		assertEquals(new BigDecimal("1234817"), jdbc.queryForObject("SELECT total_minor FROM upgrade_v13.invoices WHERE id = ?", BigDecimal.class, invoice));
		assertEquals(new BigDecimal("-125"), jdbc.queryForObject("SELECT amount_minor FROM upgrade_v13.invoice_lines WHERE invoice_id = ?", BigDecimal.class, invoice));
		assertEquals(new BigDecimal("1234817"), jdbc.queryForObject("SELECT amount_minor FROM upgrade_v13.payment_attempts WHERE invoice_id = ?", BigDecimal.class, invoice));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void rejectsSubscriptionItemsFromAnotherTenant() {
		UUID firstTenant = UUID.randomUUID();
		UUID secondTenant = UUID.randomUUID();
		UUID subscription = UUID.randomUUID();
		UUID plan = UUID.randomUUID();
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)",
				firstTenant, "First", "first-" + suffix, "active");
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)",
				secondTenant, "Second", "second-" + suffix, "active");
		withTenant(firstTenant, () -> {
			jdbc.update("INSERT INTO subscriptions (id, tenant_id, status, current_period_start, current_period_end) "
					+ "VALUES (?, ?, ?, now(), now() + interval '1 month')", subscription, firstTenant, "active");
			return null;
		});
		withTenant(secondTenant, () -> {
			jdbc.update("INSERT INTO plans (id, tenant_id, name, code, pricing_model, billing_interval, amount_minor, currency) "
							+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?)", plan, secondTenant, "Plan", "PLAN", "flat", "monthly", 1000, "USD");
			return null;
		});

		assertThrows(DataIntegrityViolationException.class, () -> withTenant(firstTenant, () -> jdbc.update(
				"INSERT INTO subscription_items (id, tenant_id, subscription_id, plan_id, quantity) "
						+ "VALUES (?, ?, ?, ?, ?)",
				UUID.randomUUID(), firstTenant, subscription, plan, 1)));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void enforcesInvoiceNumberUniquenessPerTenant() {
		UUID tenant = UUID.randomUUID();
		String slug = "invoice-" + UUID.randomUUID().toString().substring(0, 8);
		jdbc.update("INSERT INTO tenants (id, name, slug, status) VALUES (?, ?, ?, ?)",
				tenant, "Tenant", slug, "active");
		String insert = "INSERT INTO invoices (id, tenant_id, invoice_number, status, invoice_type, currency, total_minor) "
				+ "VALUES (?, ?, ?, ?, ?, ?, ?)";
		withTenant(tenant, () -> {
			jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000);
			return null;
		});
		assertThrows(DataIntegrityViolationException.class, () -> withTenant(tenant,
				() -> jdbc.update(insert, UUID.randomUUID(), tenant, "INV-1", "draft", "regular", "USD", 1000)));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void apiBillingFlowPersistsPaymentOutcomesAndEnforcesTenantIsolation() throws Exception {
		String suffix = UUID.randomUUID().toString();
		String firstSlug = "flow-" + suffix.substring(0, 8);
		String firstTenantJson = """
				{"name":"Flow tenant","slug":"%s","timezone":"UTC","currency":"USD"}
				""".formatted(firstSlug);

		MvcResult firstTenantResult = mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", "tenant-" + suffix)
				.contentType("application/json")
				.content(firstTenantJson))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.slug", is(firstSlug))).andReturn();

		UUID firstTenant = tenantId(firstSlug);
		jdbc.update("UPDATE tenants SET name = 'Changed tenant' WHERE id = ?", firstTenant);
		MvcResult webhookResult = mockMvc.perform(post("/api/v1/webhooks")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.contentType("application/json")
				.content("""
						{"url":"https://8.8.8.8/webhook","events":["INVOICE_PAID","DUNNING_STARTED"],"maxAttempts":4}
						"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.signingSecret").exists())
				.andReturn();
		UUID endpointId = withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT id FROM webhook_endpoints WHERE tenant_id = ?",
				(result, row) -> result.getObject(1, UUID.class), firstTenant));
		String storedSecret = withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT signing_secret FROM webhook_endpoints WHERE id = ?", String.class, endpointId));
		assertTrue(storedSecret.startsWith("enc:v1:"));
		assertFalse(webhookResult.getResponse().getContentAsString().contains(storedSecret));
		withTenant(firstTenant, () -> {
			jdbc.update("UPDATE webhook_endpoints SET signing_secret = ? WHERE id = ?",
					"legacy-signing-secret", endpointId);
			return null;
		});
		webhookSecretEncryptionRunner.run(new DefaultApplicationArguments(new String[0]));
		String upgradedSecret = withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT signing_secret FROM webhook_endpoints WHERE id = ?", String.class, endpointId));
		assertTrue(upgradedSecret.startsWith("enc:v1:"));
		assertEquals("legacy-signing-secret", webhookSecretCipher.decrypt(upgradedSecret));
		MvcResult replayTenantResult = mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", "tenant-" + suffix)
				.contentType("application/json")
				.content(firstTenantJson))
				.andExpect(status().isCreated()).andReturn();
		assertEquals(firstTenantResult.getResponse().getContentAsString(),
				replayTenantResult.getResponse().getContentAsString());
		mockMvc.perform(post("/api/v1/tenants").servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin")).header("Idempotency-Key", "tenant-" + suffix)
				.contentType("application/json").content(firstTenantJson.replace("Flow tenant", "Another tenant")))
				.andExpect(status().isConflict());
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM tenants WHERE slug = ?", Integer.class, firstSlug));

		mockMvc.perform(get("/api/v1/plans")
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isUnauthorized())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(401)))
				.andExpect(jsonPath("$.detail").exists());
		mockMvc.perform(post("/api/v1/plans")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.contentType("application/json")
				.content("{"))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(400)))
				.andExpect(jsonPath("$.detail").exists());
		mockMvc.perform(get("/api/v1/plans")
				.with(tenantJwt(UUID.randomUUID()))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isForbidden())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(403)));

		String planCode = "FLOW_" + suffix.substring(0, 8).toUpperCase();
		mockMvc.perform(post("/api/v1/plans")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "plan-" + suffix)
				.contentType("application/json")
				.content("""
						{"name":"Flow plan","code":"%s","description":null,
						"pricingModel":"FLAT","billingInterval":"MONTHLY",
						"amountMinor":2500,"currency":"USD","trialDays":0}
						""".formatted(planCode)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.amountMinor", is(2500)));
		UUID planId = withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), firstTenant, planCode));

		UUID paidSubscription = createSubscription(firstTenant, planId, "paid-" + suffix);
		UUID paidInvoice = invoiceId(firstTenant, paidSubscription);
		TenantContext.setTenantId(firstTenant);
		try {
			transactionTemplate.execute(status -> dunningService.processDueRetries());
		} finally {
			TenantContext.clear();
		}
		mockMvc.perform(get("/api/v1/invoices/{id}", paidInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("OPEN")))
				.andExpect(jsonPath("$.totalMinor", is(2500)));
		MvcResult firstPayment = mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", paidInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "pay-" + suffix)
				.contentType("application/json")
				.content("{\"succeed\":true}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status", is("SUCCEEDED"))).andReturn();
		MvcResult replayPayment = mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", paidInvoice)
				.with(tenantJwt(firstTenant)).header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "pay-" + suffix).contentType("application/json")
				.content("{\"succeed\":true}")).andExpect(status().isCreated()).andReturn();
		assertEquals(firstPayment.getResponse().getContentAsString(), replayPayment.getResponse().getContentAsString());
		mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", paidInvoice)
				.with(tenantJwt(firstTenant)).header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "pay-" + suffix).contentType("application/json")
				.content("{\"succeed\":false}")).andExpect(status().isConflict());
		assertEquals(1, withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT count(*) FROM payment_attempts WHERE invoice_id = ?", Integer.class, paidInvoice)));
		mockMvc.perform(get("/api/v1/invoices/{id}", paidInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("PAID")));
		mockMvc.perform(get("/api/v1/subscriptions/{id}", paidSubscription)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("ACTIVE")));
		TenantContext.setTenantId(firstTenant);
		try {
			assertTrue(outboxDispatcher.dispatchPending() > 0);
		} finally {
			TenantContext.clear();
		}
		assertEquals(1, withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT count(*) FROM webhook_deliveries WHERE tenant_id = ? AND endpoint_id = ? "
						+ "AND event_type = 'invoice.paid' AND source_event_id IS NOT NULL",
				Integer.class, firstTenant, endpointId)));
		assertSignedDeliveryReceived(firstTenant, endpointId, "invoice.paid",
				new WebhookSecretCipher(ROTATED_WEBHOOK_ENCRYPTION_KEY, TEST_WEBHOOK_ENCRYPTION_KEY));

		UUID failedSubscription = createSubscription(firstTenant, planId, "failed-" + suffix);
		UUID failedInvoice = invoiceId(firstTenant, failedSubscription);
		double failedPaymentsBefore = meterRegistry.counter("billing.payment", "result", "failure").count();
		mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", failedInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "failed-pay-" + suffix)
				.contentType("application/json")
				.content("{\"succeed\":false}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status", is("FAILED")));
		assertEquals(failedPaymentsBefore + 1,
				meterRegistry.counter("billing.payment", "result", "failure").count());
		mockMvc.perform(get("/actuator/prometheus")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("billing_payment_total{result=\"failure\"}")))
				.andExpect(content().string(containsString("billing_invoice_open_age_seconds_count")));
		mockMvc.perform(get("/api/v1/invoices/{id}", failedInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("PAST_DUE")));
		mockMvc.perform(get("/api/v1/subscriptions/{id}", failedSubscription)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("PAST_DUE")));
		TenantContext.setTenantId(firstTenant);
		try {
			assertTrue(outboxDispatcher.dispatchPending() > 0);
		} finally {
			TenantContext.clear();
		}
		assertSignedDeliveryReceived(firstTenant, endpointId, "dunning.started");

		String secondSlug = "other-" + suffix.substring(0, 8);
		mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", "other-tenant-" + suffix)
				.contentType("application/json")
				.content("""
						{"name":"Other tenant","slug":"%s","timezone":"UTC","currency":"USD"}
						""".formatted(secondSlug)))
				.andExpect(status().isCreated());
		UUID secondTenant = tenantId(secondSlug);
		mockMvc.perform(get("/api/v1/plans/{id}", planId)
				.with(tenantJwt(secondTenant))
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isNotFound());

		String token = signedTenantToken(secondTenant);
		mockMvc.perform(get("/api/v1/subscriptions/{id}", paidSubscription)
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(404)));
		mockMvc.perform(get("/api/v1/invoices/{id}", paidInvoice)
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/webhooks")
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$").isEmpty());
		mockMvc.perform(post("/api/v1/webhooks/{id}/disable", endpointId)
				.header("Authorization", "Bearer " + token)
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/webhooks")
				.header("Authorization", "Bearer " + hmacSignedTenantToken(secondTenant))
				.header("X-Tenant-ID", secondTenant))
				.andExpect(status().isUnauthorized());
		TenantContext.clear();
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> planRepository.findById(planId).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> subscriptionRepository.findById(paidSubscription).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> invoiceRepository.findById(paidInvoice).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> webhookEndpointRepository.findById(endpointId).isPresent()));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void adminInvoiceActionsAreAuthorizedIdempotentAndDoNotLogWebhookSecrets() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID tenantId = provisionTenant(
				"operator-" + suffix.substring(0, 8), "operator-tenant-" + suffix);
		UUID planId = createPlan(tenantId, "OP_" + suffix.substring(0, 8).toUpperCase(),
				"operator-plan-" + suffix);

		MvcResult webhookResult = mockMvc.perform(post("/api/v1/webhooks")
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.contentType("application/json")
				.content("""
						{"url":"https://8.8.8.8/operator","events":["INVOICE_PAYMENT_FAILED"],"maxAttempts":4}
						"""))
				.andExpect(status().isCreated())
				.andReturn();
		String signingSecret = objectMapper.readTree(webhookResult.getResponse().getContentAsString())
				.get("signingSecret").asText();

		UUID writeOffInvoice = invoiceId(tenantId,
				createSubscription(tenantId, planId, "operator-writeoff-sub-" + suffix));
		UUID retryInvoice = invoiceId(tenantId,
				createSubscription(tenantId, planId, "operator-retry-sub-" + suffix));
		withTenant(tenantId, () -> {
			jdbc.update("UPDATE invoices SET status = 'PAST_DUE' WHERE id IN (?, ?)",
					writeOffInvoice, retryInvoice);
			return null;
		});

		String writeOffKey = "operator-writeoff-" + suffix;
		mockMvc.perform(post("/api/v1/invoices/{id}/write-off", writeOffInvoice)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", writeOffKey))
				.andExpect(status().isForbidden());

		MvcResult writeOff = mockMvc.perform(post("/api/v1/invoices/{id}/write-off", writeOffInvoice)
				.with(adminJwt("integration-admin"))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", writeOffKey))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("UNCOLLECTIBLE")))
				.andReturn();
		MvcResult writeOffReplay = mockMvc.perform(post("/api/v1/invoices/{id}/write-off", writeOffInvoice)
				.with(adminJwt("integration-admin"))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", writeOffKey))
				.andExpect(status().isOk())
				.andReturn();
		assertEquals(writeOff.getResponse().getContentAsString(),
				writeOffReplay.getResponse().getContentAsString());
		String auditDetails = withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT COALESCE(details::text, '') FROM audit_logs "
						+ "WHERE entity_id = ? AND action = 'invoice.written_off'",
				String.class, writeOffInvoice));
		assertFalse(auditDetails.contains(signingSecret));
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM audit_logs WHERE entity_id = ? AND action = 'invoice.written_off'",
				Integer.class, writeOffInvoice)));

		String retryKey = "operator-retry-" + suffix;
		MvcResult retry = mockMvc.perform(post("/api/v1/invoices/{id}/retry-payment", retryInvoice)
				.with(adminJwt("integration-admin"))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", retryKey))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status", is("SUCCEEDED")))
				.andReturn();
		MvcResult retryReplay = mockMvc.perform(post("/api/v1/invoices/{id}/retry-payment", retryInvoice)
				.with(adminJwt("integration-admin"))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", retryKey))
				.andExpect(status().isCreated())
				.andReturn();
		assertEquals(retry.getResponse().getContentAsString(),
				retryReplay.getResponse().getContentAsString());
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM payment_attempts WHERE invoice_id = ?",
				Integer.class, retryInvoice)));
		assertEquals("paid", withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT status FROM invoices WHERE id = ?", String.class, retryInvoice)));
	}

	private String signedTenantToken(UUID tenantId) throws Exception {
		var encoder = Base64.getUrlEncoder().withoutPadding();
		String header = encoder.encodeToString(
				"{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"billing-test-key\"}"
				.getBytes(StandardCharsets.UTF_8));
		String payload = encoder.encodeToString(("""
				{"sub":"integration-test","iss":"https://billing.test/","aud":"billing-test",\
				"exp":%d,"tenant_id":"%s","scope":"billing:tenant"}
				""").formatted(java.time.Instant.now().plusSeconds(300).getEpochSecond(), tenantId)
				.getBytes(StandardCharsets.UTF_8));
		String input = header + "." + payload;
		Signature signature = Signature.getInstance("SHA256withRSA");
		signature.initSign(JWT_KEY_PAIR.getPrivate());
		signature.update(input.getBytes(StandardCharsets.US_ASCII));
		return input + "." + encoder.encodeToString(signature.sign());
	}

	private String hmacSignedTenantToken(UUID tenantId) throws Exception {
		var encoder = Base64.getUrlEncoder().withoutPadding();
		String header = encoder.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}"
				.getBytes(StandardCharsets.UTF_8));
		String payload = encoder.encodeToString(("""
				{"sub":"integration-test","iss":"https://billing.test/","aud":"billing-test",\
				"exp":%d,"tenant_id":"%s","scope":"billing:tenant"}
				""").formatted(java.time.Instant.now().plusSeconds(300).getEpochSecond(), tenantId)
				.getBytes(StandardCharsets.UTF_8));
		String input = header + "." + payload;
		Mac mac = Mac.getInstance("HmacSHA256");
		mac.init(new SecretKeySpec(Base64.getDecoder().decode(TEST_JWT_SECRET), "HmacSHA256"));
		return input + "." + encoder.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.US_ASCII)));
	}

	private static KeyPair generateJwtKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		} catch (GeneralSecurityException exception) {
			throw new ExceptionInInitializerError(exception);
		}
	}

	private static HttpServer startJwksServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			byte[] jwks = jwksDocument().getBytes(StandardCharsets.UTF_8);
			server.createContext("/jwks", exchange -> {
				exchange.getResponseHeaders().set("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, jwks.length);
				try (var responseBody = exchange.getResponseBody()) {
					responseBody.write(jwks);
				}
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new ExceptionInInitializerError(exception);
		}
	}

	private static String jwksDocument() {
		RSAPublicKey publicKey = (RSAPublicKey) JWT_KEY_PAIR.getPublic();
		return """
				{"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"billing-test-key",\
				"n":"%s","e":"%s"}]}
				""".formatted(base64Url(unsigned(publicKey.getModulus())),
				base64Url(unsigned(publicKey.getPublicExponent())));
	}

	private static byte[] unsigned(BigInteger integer) {
		byte[] bytes = integer.toByteArray();
		return bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
	}

	private static String base64Url(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String jwksUri() {
		return "http://127.0.0.1:" + JWKS_SERVER.getAddress().getPort() + "/jwks";
	}

	private void assertSignedDeliveryReceived(UUID tenantId, UUID endpointId, String expectedEvent) throws Exception {
		assertSignedDeliveryReceived(tenantId, endpointId, expectedEvent, webhookSecretCipher);
	}

	private void assertSignedDeliveryReceived(UUID tenantId, UUID endpointId, String expectedEvent,
			WebhookSecretCipher deliverySecretCipher) throws Exception {
		HttpServer receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		AtomicReference<String> body = new AtomicReference<>();
		AtomicReference<String> signature = new AtomicReference<>();
		AtomicReference<String> event = new AtomicReference<>();
		receiver.createContext("/webhook", exchange -> {
			body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			signature.set(exchange.getRequestHeaders().getFirst("X-Billing-Signature"));
			event.set(exchange.getRequestHeaders().getFirst("X-Billing-Event"));
			exchange.sendResponseHeaders(204, -1);
			exchange.close();
		});
		receiver.start();
		try (var client = HttpClients.createDefault()) {
			String url = "http://127.0.0.1:" + receiver.getAddress().getPort() + "/webhook";
			withTenant(tenantId, () -> jdbc.update(
					"UPDATE webhook_endpoints SET url = ? WHERE id = ?", url, endpointId));
			WebhookUrlValidator validator = mock(WebhookUrlValidator.class);
			when(validator.validate(url)).thenReturn(URI.create(url));
			double successfulDeliveriesBefore = meterRegistry.counter(
					"billing.webhook.delivery", "result", "success").count();
			var deliveryService = new WebhookDeliveryService(webhookDeliveryRepository,
					webhookEndpointRepository, webhookSigner, validator, deliverySecretCipher, client,
					billingAlertService);
			TenantContext.setTenantId(tenantId);
			try {
				Integer dispatched = transactionTemplate.execute(status -> deliveryService.dispatchDue());
				assertEquals(1, dispatched);
				assertEquals(successfulDeliveriesBefore + 1, meterRegistry.counter(
						"billing.webhook.delivery", "result", "success").count());
			} finally {
				TenantContext.clear();
			}
			assertEquals(expectedEvent, event.get());
			assertTrue(signature.get().startsWith("t="));
			long timestamp = Long.parseLong(signature.get().split(",")[0].substring(2));
			assertTrue(Math.abs(java.time.Instant.now().getEpochSecond() - timestamp) <= 300);
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec("legacy-signing-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
			String digest = HexFormat.of().formatHex(mac.doFinal(
					(timestamp + "." + body.get()).getBytes(StandardCharsets.UTF_8)));
			assertEquals("t=" + timestamp + ",v1=" + digest, signature.get());
		} finally {
			receiver.stop(0);
		}
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void openApiDocumentsEveryIdempotencyHeader() throws Exception {
		String suffix = UUID.randomUUID().toString().substring(0, 8);
		UUID tenantId = provisionTenant("docs-" + suffix, "docs-" + suffix);
		String body = mockMvc.perform(get("/v3/api-docs")
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		JsonNode paths = objectMapper.readTree(body).path("paths");
		String[][] operations = {
				{"/api/v1/tenants", "post"},
				{"/api/v1/plans", "post"},
				{"/api/v1/subscriptions", "post"},
				{"/api/v1/subscriptions/{id}/cancel", "patch"},
				{"/api/v1/subscriptions/{id}/reactivate", "post"},
				{"/api/v1/subscriptions/{id}/pause", "post"},
				{"/api/v1/subscriptions/{id}/resume", "post"},
				{"/api/v1/subscriptions/{id}/plan", "patch"},
				{"/api/v1/subscriptions/{id}/quantity", "patch"},
				{"/api/v1/subscriptions/{subscriptionId}/usage-records", "post"},
				{"/api/v1/invoices/{invoiceId}/payment-attempts", "post"}
		};
		for (String[] operation : operations) {
			JsonNode parameters = paths.path(operation[0]).path(operation[1]).path("parameters");
			boolean found = false;
			for (JsonNode parameter : parameters) {
				if ("Idempotency-Key".equals(parameter.path("name").asString())
						&& "header".equals(parameter.path("in").asString())) {
					found = true;
					if (operation[0].endsWith("/usage-records")) {
						assertTrue(parameter.path("required").asBoolean());
					}
				}
			}
			assertTrue(found, "Missing Idempotency-Key for " + operation[1] + " " + operation[0]);
		}
		JsonNode conflictSchema = paths.path("/api/v1/plans").path("post").path("responses")
				.path("409").path("content").path("application/problem+json").path("schema");
		assertFalse(conflictSchema.isMissingNode(), "Plan conflict must document problem details");
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void concurrentIdenticalPlanRequestsCreateOneResourceAndRejectChangedPayload() throws Exception {
		String suffix = UUID.randomUUID().toString();
		String slug = "race-" + suffix.substring(0, 8);
		UUID tenantId = provisionTenant(slug, "race-tenant-" + suffix);
		String code = "RACE_" + suffix.substring(0, 8).toUpperCase();
		String request = planRequest(code, 4200);
		String key = "race-plan-" + suffix;
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Callable<MvcResult> createPlan = () -> {
				ready.countDown();
				if (!start.await(10, TimeUnit.SECONDS)) {
					throw new IllegalStateException("Concurrent plan test was not released");
				}
				return mockMvc.perform(post("/api/v1/plans")
						.with(tenantJwt(tenantId))
						.header("X-Tenant-ID", tenantId)
						.header("Idempotency-Key", key)
						.contentType("application/json")
						.content(request))
						.andReturn();
			};
			Future<MvcResult> first = executor.submit(createPlan);
			Future<MvcResult> second = executor.submit(createPlan);
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();

			MvcResult firstResult = first.get(30, TimeUnit.SECONDS);
			MvcResult secondResult = second.get(30, TimeUnit.SECONDS);
			assertEquals(201, firstResult.getResponse().getStatus());
			assertEquals(201, secondResult.getResponse().getStatus());
			assertEquals(firstResult.getResponse().getContentAsString(),
					secondResult.getResponse().getContentAsString());
			UUID planId = withTenant(tenantId, () -> jdbc.queryForObject(
					"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
					(result, row) -> result.getObject(1, UUID.class), tenantId, code));
			assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
					"SELECT count(*) FROM plans WHERE tenant_id = ? AND code = ?",
					Integer.class, tenantId, code)));
			assertTrue(firstResult.getResponse().getContentAsString().contains(planId.toString()));
			assertTrue(secondResult.getResponse().getContentAsString().contains(planId.toString()));
			withTenant(tenantId, () -> jdbc.update("UPDATE plans SET amount_minor = ? WHERE id = ?", 4700, planId));
			MvcResult replay = mockMvc.perform(post("/api/v1/plans")
					.with(tenantJwt(tenantId))
					.header("X-Tenant-ID", tenantId)
					.header("Idempotency-Key", key)
					.contentType("application/json")
					.content(request))
					.andExpect(status().isCreated())
					.andReturn();
			assertEquals(firstResult.getResponse().getContentAsString(), replay.getResponse().getContentAsString());

			mockMvc.perform(post("/api/v1/plans")
					.with(tenantJwt(tenantId))
					.header("X-Tenant-ID", tenantId)
					.header("Idempotency-Key", key)
					.contentType("application/json")
					.content(planRequest(code, 4300)))
					.andExpect(status().isConflict())
					.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
					.andExpect(jsonPath("$.status", is(409)))
					.andExpect(jsonPath("$.detail").exists());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void concurrentRenewalJobRunsCreateOnlyOneRenewalInvoice() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID tenantId = provisionTenant(
				"renew-" + suffix.substring(0, 8), "renew-tenant-" + suffix);
		String code = "RENEW_" + suffix.substring(0, 8).toUpperCase();
		UUID planId = createPlan(tenantId, code, "renew-plan-" + suffix);
		UUID subscriptionId = createSubscription(tenantId, planId, "renew-sub-" + suffix);
		withTenant(tenantId, () -> {
			jdbc.update("UPDATE plans SET pricing_model = 'per_seat' WHERE id = ?", planId);
			jdbc.update("UPDATE subscription_items SET quantity = 3 WHERE subscription_id = ?", subscriptionId);
			jdbc.update("UPDATE subscriptions SET current_period_start = now() - interval '2 months', "
					+ "current_period_end = now() - interval '1 minute' WHERE id = ?", subscriptionId);
			return null;
		});
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?",
				Integer.class, subscriptionId)));

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Runnable runRenewals = () -> {
				ready.countDown();
				try {
					if (!start.await(10, TimeUnit.SECONDS)) {
						throw new IllegalStateException("Concurrent renewal test was not released");
					}
				} catch (InterruptedException exception) {
					Thread.currentThread().interrupt();
					throw new IllegalStateException("Concurrent renewal test was interrupted", exception);
				}
				renewalJob.processRenewals();
			};
			Future<?> first = executor.submit(runRenewals);
			Future<?> second = executor.submit(runRenewals);
			assertTrue(ready.await(10, TimeUnit.SECONDS));
			start.countDown();
			first.get(30, TimeUnit.SECONDS);
			second.get(30, TimeUnit.SECONDS);

			TenantContext.setTenantId(tenantId);
			try {
				assertEquals(0, renewalService.processDueRenewals());
			} finally {
				TenantContext.clear();
			}
			assertEquals(2, withTenant(tenantId, () -> jdbc.queryForObject(
					"SELECT count(*) FROM invoices WHERE subscription_id = ?",
					Integer.class, subscriptionId)));
			assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
					"SELECT count(*) FROM invoices WHERE subscription_id = ? AND subtotal_minor = 9000",
					Integer.class, subscriptionId)));
			assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
					"SELECT count(*) FROM payment_attempts WHERE invoice_id IN "
							+ "(SELECT id FROM invoices WHERE subscription_id = ? AND subtotal_minor = 9000)",
					Integer.class, subscriptionId)));
		} finally {
			executor.shutdownNow();
		}
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void renewalRecoversAfterAnInstanceDiesWithAnExpiredLockWithoutCreatingDuplicates() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID tenantId = provisionTenant(
				"recover-" + suffix.substring(0, 8), "recover-tenant-" + suffix);
		String code = "RECOVER_" + suffix.substring(0, 8).toUpperCase();
		UUID planId = createPlan(tenantId, code, "recover-plan-" + suffix);
		UUID subscriptionId = createSubscription(tenantId, planId, "recover-sub-" + suffix);
		withTenant(tenantId, () -> {
			jdbc.update("UPDATE plans SET pricing_model = 'per_seat' WHERE id = ?", planId);
			jdbc.update("UPDATE subscription_items SET quantity = 3 WHERE subscription_id = ?", subscriptionId);
			jdbc.update("UPDATE subscriptions SET current_period_start = now() - interval '2 months', "
					+ "current_period_end = now() - interval '1 minute' WHERE id = ?", subscriptionId);
			return null;
		});

		jdbc.update("""
				INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
				VALUES ('subscriptionRenewalJob', now() - interval '1 second',
						now() - interval '15 minutes', 'terminated-instance')
				ON CONFLICT (name) DO UPDATE SET
					lock_until = EXCLUDED.lock_until,
					locked_at = EXCLUDED.locked_at,
					locked_by = EXCLUDED.locked_by
				""");

		renewalJob.processRenewals();

		assertEquals(2, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?",
				Integer.class, subscriptionId)));
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ? AND subtotal_minor = 9000",
				Integer.class, subscriptionId)));
		assertEquals(0, withTenant(tenantId, renewalService::processDueRenewals));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void limitsWebhookRegistrationToOneHundredWritesPerTenantPerMinute() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID firstTenant = provisionTenant(
				"rate-" + suffix.substring(0, 8), "rate-tenant-" + suffix);
		String request = """
				{"url":"https://8.8.8.8/webhook","events":["INVOICE_PAID"],"maxAttempts":4}
				""";

		for (int requestNumber = 0; requestNumber < 100; requestNumber++) {
			mockMvc.perform(post("/api/v1/webhooks")
					.with(tenantJwt(firstTenant))
					.header("X-Tenant-ID", firstTenant)
					.contentType("application/json")
					.content(request))
					.andExpect(status().isCreated());
		}

		assertEquals(100, withTenant(firstTenant, () -> jdbc.queryForObject(
				"SELECT count(*) FROM tenant_write_rate_limit_events WHERE tenant_id = ?",
				Integer.class, firstTenant)), "The first 100 writes must be recorded in the rolling window");

		var rejectedRequest = mockMvc.perform(post("/api/v1/webhooks")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.contentType("application/json")
				.content(request));
		MvcResult rejectedResponse = rejectedRequest.andReturn();
		assertEquals(429, rejectedResponse.getResponse().getStatus(),
				"Expected the 101st write to be rate limited, but received "
						+ rejectedResponse.getResponse().getStatus() + ": "
						+ rejectedResponse.getResponse().getContentAsString());

		rejectedRequest
				.andExpect(status().isTooManyRequests())
				.andExpect(header().exists("Retry-After"))
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(429)))
				.andExpect(jsonPath("$.code", is("RATE_LIMIT_EXCEEDED")));

		UUID secondTenant = provisionTenant(
				"rate-other-" + suffix.substring(0, 8), "rate-other-tenant-" + suffix);
		mockMvc.perform(post("/api/v1/webhooks")
				.with(tenantJwt(secondTenant))
				.header("X-Tenant-ID", secondTenant)
				.contentType("application/json")
				.content(request))
				.andExpect(status().isCreated());
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void subscriptionRetriesReturnOriginalResponseAndRejectChangedRequests() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID tenantId = provisionTenant("sub-" + suffix.substring(0, 8), "sub-tenant-" + suffix);
		UUID planId = createPlan(tenantId, "SUB_" + suffix.substring(0, 8).toUpperCase(), "sub-plan-" + suffix);
		String body = """
				{"planId":"%s","quantity":1,"trialDays":0,"taxPercentage":0}
				""".formatted(planId);
		String key = "sub-request-" + suffix;
		MvcResult original = mockMvc.perform(post("/api/v1/subscriptions")
				.with(tenantJwt(tenantId)).header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", key).contentType("application/json").content(body))
				.andExpect(status().isCreated()).andReturn();
		UUID subscriptionId = UUID.fromString(objectMapper.readTree(original.getResponse().getContentAsString())
				.path("id").asString());
		withTenant(tenantId, () -> jdbc.update(
				"UPDATE subscription_items SET quantity = 2 WHERE subscription_id = ?", subscriptionId));
		MvcResult replay = mockMvc.perform(post("/api/v1/subscriptions")
				.with(tenantJwt(tenantId)).header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", key).contentType("application/json").content(body))
				.andExpect(status().isCreated()).andReturn();
		assertEquals(original.getResponse().getContentAsString(), replay.getResponse().getContentAsString());
		mockMvc.perform(post("/api/v1/subscriptions")
				.with(tenantJwt(tenantId)).header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", key).contentType("application/json")
				.content(body.replace("\"quantity\":1", "\"quantity\":3")))
				.andExpect(status().isConflict())
				.andExpect(content().contentTypeCompatibleWith("application/problem+json"))
				.andExpect(jsonPath("$.status", is(409)));
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?", Integer.class, subscriptionId)));
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void usageRecordsAreIdempotentAndBilledOnRenewal() throws Exception {
		String suffix = UUID.randomUUID().toString();
		UUID tenantId = provisionTenant(
				"usage-" + suffix.substring(0, 8), "usage-tenant-" + suffix);
		String code = "USAGE_" + suffix.substring(0, 8).toUpperCase();
		mockMvc.perform(post("/api/v1/plans")
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-plan-" + suffix)
				.contentType("application/json")
				.content("""
						{"name":"Usage plan","code":"%s","description":null,
						"pricingModel":"USAGE","billingInterval":"MONTHLY",
						"amountMinor":75,"currency":"USD","trialDays":0}
						""".formatted(code)))
				.andExpect(status().isCreated());
		UUID planId = withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), tenantId, code));
		UUID subscriptionId = createSubscription(tenantId, planId, "usage-sub-" + suffix);
		assertEquals(0, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?",
				Integer.class, subscriptionId)));

		MvcResult originalUsage = mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":4}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.quantity", is(4))).andReturn();
		mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":4}"))
				.andExpect(status().isCreated());
		assertEquals(1, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT count(*) FROM usage_records WHERE subscription_id = ?",
				Integer.class, subscriptionId)));
		mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":5}"))
				.andExpect(status().isConflict());

		withTenant(tenantId, () -> {
			jdbc.update("UPDATE usage_records SET occurred_at = now() - interval '2 minutes' "
					+ "WHERE subscription_id = ?", subscriptionId);
			jdbc.update("UPDATE subscriptions SET current_period_start = now() - interval '1 month', "
					+ "current_period_end = now() - interval '1 minute' WHERE id = ?", subscriptionId);
			return null;
		});
		TenantContext.setTenantId(tenantId);
		try {
			assertEquals(1, renewalService.processDueRenewals());
		} finally {
			TenantContext.clear();
		}

		UUID invoiceId = invoiceId(tenantId, subscriptionId);
		assertEquals(300, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT subtotal_minor FROM invoices WHERE id = ?", Long.class, invoiceId)));
		assertEquals(4, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT quantity FROM invoice_lines WHERE invoice_id = ?", Integer.class, invoiceId)));
		assertEquals(invoiceId, withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT invoice_id FROM usage_records WHERE subscription_id = ?",
				(result, row) -> result.getObject(1, UUID.class), subscriptionId)));
		MvcResult replayUsage = mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId)).header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix).contentType("application/json")
				.content("{\"quantity\":4}")).andExpect(status().isCreated()).andReturn();
		assertEquals(originalUsage.getResponse().getContentAsString(), replayUsage.getResponse().getContentAsString());
	}

	private UUID createSubscription(UUID tenantId, UUID planId, String idempotencyKey) throws Exception {
		mockMvc.perform(post("/api/v1/subscriptions")
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", idempotencyKey)
				.contentType("application/json")
				.content("""
						{"planId":"%s","quantity":1,"trialDays":0,"taxPercentage":0}
						""".formatted(planId)))
				.andExpect(status().isCreated());
		return withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT id FROM subscriptions WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 1",
				(result, row) -> result.getObject(1, UUID.class), tenantId));
	}

	private UUID invoiceId(UUID tenantId, UUID subscriptionId) {
		return withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT id FROM invoices WHERE subscription_id = ? ORDER BY created_at DESC LIMIT 1",
				(result, row) -> result.getObject(1, UUID.class), subscriptionId));
	}

	private <T> T withTenant(UUID tenantId, Supplier<T> action) {
		TenantContext.setTenantId(tenantId);
		try {
			return transactionTemplate.execute(status -> action.get());
		} finally {
			TenantContext.clear();
		}
	}

	private static String databaseUrl() {
		return POSTGRES == null ? EXTERNAL_DATABASE_URL : POSTGRES.getJdbcUrl();
	}

	private static String databaseUsername() {
		return POSTGRES == null
				? System.getProperty("billing.integration.database-username",
						System.getenv().getOrDefault("DATABASE_USER", "billing_app"))
				: TEST_DATABASE_USER;
	}

	private static String databasePassword() {
		return POSTGRES == null
				? System.getenv().getOrDefault("DATABASE_PASSWORD",
						System.getenv().getOrDefault("POSTGRES_PASSWORD", "billing"))
				: TEST_DATABASE_PASSWORD;
	}

	private UUID tenantId(String slug) {
		return jdbc.queryForObject("SELECT id FROM tenants WHERE slug = ?",
				(result, row) -> result.getObject(1, UUID.class), slug);
	}

	private UUID provisionTenant(String slug, String idempotencyKey) throws Exception {
		mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", idempotencyKey)
				.contentType("application/json")
				.content("""
						{"name":"Integration tenant","slug":"%s","timezone":"UTC","currency":"USD"}
						""".formatted(slug)))
				.andExpect(status().isCreated());
		return tenantId(slug);
	}

	private UUID createPlan(UUID tenantId, String code, String idempotencyKey) throws Exception {
		mockMvc.perform(post("/api/v1/plans")
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", idempotencyKey)
				.contentType("application/json")
				.content(planRequest(code, 3000)))
				.andExpect(status().isCreated());
		return withTenant(tenantId, () -> jdbc.queryForObject(
				"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), tenantId, code));
	}

	private String planRequest(String code, long amountMinor) {
		return """
				{"name":"Integration plan","code":"%s","description":null,
				"pricingModel":"FLAT","billingInterval":"MONTHLY",
				"amountMinor":%d,"currency":"USD","trialDays":0}
				""".formatted(code, amountMinor);
	}

	private org.springframework.test.web.servlet.request.RequestPostProcessor adminJwt(String subject) {
		return jwt().jwt(token -> token.subject(subject))
				.authorities(new SimpleGrantedAuthority("SCOPE_billing:admin"));
	}

	private org.springframework.test.web.servlet.request.RequestPostProcessor tenantJwt(UUID tenantId) {
		return jwt().jwt(token -> token.subject("tenant-" + tenantId)
				.claim("tenant_id", tenantId.toString()))
				.authorities(new SimpleGrantedAuthority("SCOPE_billing:tenant"));
	}

	private void insertTenant(UUID id, String slug) {
		jdbc.update("INSERT INTO tenants (id, name, status, slug, timezone, currency) "
				+ "VALUES (?, ?, ?, ?, ?, ?)", id, slug, "active", slug, "UTC", "USD");
	}
}
