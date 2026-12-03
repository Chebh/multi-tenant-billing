package com.chebh.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
import com.chebh.billing.webhook.service.OutboxDispatcher;
import com.chebh.billing.webhook.service.WebhookSecretCipher;
import com.chebh.billing.webhook.service.WebhookSecretEncryptionRunner;

@SpringBootTest
@AutoConfigureMockMvc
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
		registry.add("billing.webhook.encryption-key", () -> Base64.getEncoder().encodeToString(
				"abcdefghijklmnopqrstuvwx12345678".getBytes(StandardCharsets.UTF_8)));
		registry.add("billing.renewal.cron", () -> "-");
		registry.add("billing.dunning.cron", () -> "-");
		registry.add("billing.webhook.retry-cron", () -> "-");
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
	private MockMvc mockMvc;

	@Autowired
	private RenewalJob renewalJob;

	@Autowired
	private RenewalService renewalService;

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
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '11' AND success",
				Integer.class));
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM flyway_schema_history WHERE version = '12' AND success",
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

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void apiBillingFlowPersistsPaymentOutcomesAndEnforcesTenantIsolation() throws Exception {
		String suffix = UUID.randomUUID().toString();
		String firstSlug = "flow-" + suffix.substring(0, 8);
		String firstTenantJson = """
				{"name":"Flow tenant","slug":"%s","timezone":"UTC","currency":"USD"}
				""".formatted(firstSlug);

		mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", "tenant-" + suffix)
				.contentType("application/json")
				.content(firstTenantJson))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.slug", is(firstSlug)));

		UUID firstTenant = tenantId(firstSlug);
		MvcResult webhookResult = mockMvc.perform(post("/api/v1/webhooks")
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.contentType("application/json")
				.content("""
						{"url":"https://8.8.8.8/webhook","events":["INVOICE_PAID"],"maxAttempts":4}
						"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.signingSecret").exists())
				.andReturn();
		UUID endpointId = jdbc.queryForObject(
				"SELECT id FROM webhook_endpoints WHERE tenant_id = ?",
				(result, row) -> result.getObject(1, UUID.class), firstTenant);
		String storedSecret = jdbc.queryForObject(
				"SELECT signing_secret FROM webhook_endpoints WHERE id = ?", String.class, endpointId);
		assertTrue(storedSecret.startsWith("enc:v1:"));
		assertFalse(webhookResult.getResponse().getContentAsString().contains(storedSecret));
		jdbc.update("UPDATE webhook_endpoints SET signing_secret = ? WHERE id = ?",
				"legacy-signing-secret", endpointId);
		webhookSecretEncryptionRunner.run(new DefaultApplicationArguments(new String[0]));
		String upgradedSecret = jdbc.queryForObject(
				"SELECT signing_secret FROM webhook_endpoints WHERE id = ?", String.class, endpointId);
		assertTrue(upgradedSecret.startsWith("enc:v1:"));
		assertEquals("legacy-signing-secret", webhookSecretCipher.decrypt(upgradedSecret));
		mockMvc.perform(post("/api/v1/tenants")
				.servletPath("/api/v1/tenants")
				.with(adminJwt("integration-admin"))
				.header("Idempotency-Key", "tenant-" + suffix)
				.contentType("application/json")
				.content(firstTenantJson))
				.andExpect(status().isCreated());
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM tenants WHERE slug = ?", Integer.class, firstSlug));

		mockMvc.perform(get("/api/v1/plans")
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isUnauthorized());
		mockMvc.perform(get("/api/v1/plans")
				.with(tenantJwt(UUID.randomUUID()))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isForbidden());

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
		UUID planId = jdbc.queryForObject(
				"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), firstTenant, planCode);

		UUID paidSubscription = createSubscription(firstTenant, planId, "paid-" + suffix);
		UUID paidInvoice = invoiceId(paidSubscription);
		mockMvc.perform(get("/api/v1/invoices/{id}", paidInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status", is("OPEN")))
				.andExpect(jsonPath("$.totalMinor", is(2500)));
		mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", paidInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "pay-" + suffix)
				.contentType("application/json")
				.content("{\"succeed\":true}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status", is("SUCCEEDED")));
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
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM webhook_deliveries WHERE tenant_id = ? AND endpoint_id = ? "
						+ "AND event_type = 'invoice.paid' AND source_event_id IS NOT NULL",
				Integer.class, firstTenant, endpointId));

		UUID failedSubscription = createSubscription(firstTenant, planId, "failed-" + suffix);
		UUID failedInvoice = invoiceId(failedSubscription);
		mockMvc.perform(post("/api/v1/invoices/{id}/payment-attempts", failedInvoice)
				.with(tenantJwt(firstTenant))
				.header("X-Tenant-ID", firstTenant)
				.header("Idempotency-Key", "failed-pay-" + suffix)
				.contentType("application/json")
				.content("{\"succeed\":false}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status", is("FAILED")));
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
				.andExpect(status().isNotFound());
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
		TenantContext.clear();
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> planRepository.findById(planId).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> subscriptionRepository.findById(paidSubscription).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> invoiceRepository.findById(paidInvoice).isPresent()));
		assertEquals(Boolean.FALSE, transactionTemplate.execute(status -> webhookEndpointRepository.findById(endpointId).isPresent()));
	}

	private String signedTenantToken(UUID tenantId) throws Exception {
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
		mac.init(new SecretKeySpec("01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8),
				"HmacSHA256"));
		return input + "." + encoder.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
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
			UUID planId = jdbc.queryForObject(
					"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
					(result, row) -> result.getObject(1, UUID.class), tenantId, code);
			assertEquals(1, jdbc.queryForObject(
					"SELECT count(*) FROM plans WHERE tenant_id = ? AND code = ?",
					Integer.class, tenantId, code));
			assertTrue(firstResult.getResponse().getContentAsString().contains(planId.toString()));
			assertTrue(secondResult.getResponse().getContentAsString().contains(planId.toString()));

			mockMvc.perform(post("/api/v1/plans")
					.with(tenantJwt(tenantId))
					.header("X-Tenant-ID", tenantId)
					.header("Idempotency-Key", key)
					.contentType("application/json")
					.content(planRequest(code, 4300)))
					.andExpect(status().isConflict());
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
		jdbc.update("UPDATE subscriptions SET current_period_start = now() - interval '2 months', "
				+ "current_period_end = now() - interval '1 minute' WHERE id = ?", subscriptionId);
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?",
				Integer.class, subscriptionId));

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
			assertEquals(2, jdbc.queryForObject(
					"SELECT count(*) FROM invoices WHERE subscription_id = ?",
					Integer.class, subscriptionId));
		} finally {
			executor.shutdownNow();
		}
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
		UUID planId = jdbc.queryForObject(
				"SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), tenantId, code);
		UUID subscriptionId = createSubscription(tenantId, planId, "usage-sub-" + suffix);
		assertEquals(0, jdbc.queryForObject(
				"SELECT count(*) FROM invoices WHERE subscription_id = ?",
				Integer.class, subscriptionId));

		mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":4}"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.quantity", is(4)));
		mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":4}"))
				.andExpect(status().isCreated());
		assertEquals(1, jdbc.queryForObject(
				"SELECT count(*) FROM usage_records WHERE subscription_id = ?",
				Integer.class, subscriptionId));
		mockMvc.perform(post("/api/v1/subscriptions/{id}/usage-records", subscriptionId)
				.with(tenantJwt(tenantId))
				.header("X-Tenant-ID", tenantId)
				.header("Idempotency-Key", "usage-event-" + suffix)
				.contentType("application/json")
				.content("{\"quantity\":5}"))
				.andExpect(status().isConflict());

		jdbc.update("UPDATE usage_records SET occurred_at = now() - interval '2 minutes' "
				+ "WHERE subscription_id = ?", subscriptionId);
		jdbc.update("UPDATE subscriptions SET current_period_start = now() - interval '1 month', "
				+ "current_period_end = now() - interval '1 minute' WHERE id = ?", subscriptionId);
		TenantContext.setTenantId(tenantId);
		try {
			assertEquals(1, renewalService.processDueRenewals());
		} finally {
			TenantContext.clear();
		}

		UUID invoiceId = invoiceId(subscriptionId);
		assertEquals(300, jdbc.queryForObject(
				"SELECT subtotal_minor FROM invoices WHERE id = ?", Long.class, invoiceId));
		assertEquals(4, jdbc.queryForObject(
				"SELECT quantity FROM invoice_lines WHERE invoice_id = ?", Integer.class, invoiceId));
		assertEquals(invoiceId, jdbc.queryForObject(
				"SELECT invoice_id FROM usage_records WHERE subscription_id = ?",
				(result, row) -> result.getObject(1, UUID.class), subscriptionId));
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
		return jdbc.queryForObject(
				"SELECT id FROM subscriptions WHERE tenant_id = ? ORDER BY created_at DESC LIMIT 1",
				(result, row) -> result.getObject(1, UUID.class), tenantId);
	}

	private UUID invoiceId(UUID subscriptionId) {
		return jdbc.queryForObject(
				"SELECT id FROM invoices WHERE subscription_id = ? ORDER BY created_at DESC LIMIT 1",
				(result, row) -> result.getObject(1, UUID.class), subscriptionId);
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
		return jdbc.queryForObject("SELECT id FROM plans WHERE tenant_id = ? AND code = ?",
				(result, row) -> result.getObject(1, UUID.class), tenantId, code);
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
