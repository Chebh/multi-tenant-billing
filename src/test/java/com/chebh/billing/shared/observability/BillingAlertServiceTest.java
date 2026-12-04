package com.chebh.billing.shared.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class BillingAlertServiceTest {

	private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
	private final TenantRepository tenantRepository = mock(TenantRepository.class);
	private final InvoiceRepository invoiceRepository = mock(InvoiceRepository.class);
	private final TransactionTemplate transactionTemplate = mock(TransactionTemplate.class);
	private final BillingAlertService service = new BillingAlertService(
			meterRegistry, tenantRepository, invoiceRepository, transactionTemplate);

	@Test
	void logsRenewalStalenessOnlyUntilAJobCompletesAgain() {
		Instant now = Instant.parse("2026-01-01T04:00:00Z");
		service.renewalJobCompleted(now.minusSeconds(7201));

		List<String> alerts = service.evaluateAt(now);

		assertEquals(1, alerts.size());
		assertTrue(alerts.get(0).startsWith("renewal.job.stale"));
		assertTrue(service.evaluateAt(now.plusSeconds(60)).isEmpty());

		service.renewalJobCompleted(now.plusSeconds(60));
		assertTrue(service.evaluateAt(now.plusSeconds(61)).isEmpty());
	}

	@Test
	void logsWebhookFailureRatioOnlyAfterItRemainsHighForFifteenMinutes() {
		Instant start = Instant.parse("2026-01-01T00:00:00Z");
		for (int minute : List.of(0, 5, 10, 15)) {
			Instant at = start.plusSeconds(minute * 60L);
			service.recordWebhookDeliveryResult("failure", at);
			if (minute == 10) {
				service.recordWebhookDeliveryResult("success", at);
			}
			List<String> alerts = service.evaluateAt(at);
			if (minute < 15) {
				assertTrue(alerts.isEmpty());
			} else {
				assertEquals(1, alerts.size());
				assertTrue(alerts.get(0).startsWith("webhook.failure_ratio.over_threshold"));
			}
		}
		assertEquals(4.0, meterRegistry.counter("billing.webhook.delivery", "result", "failure").count());
		assertEquals(1.0, meterRegistry.counter("billing.webhook.delivery", "result", "success").count());
	}

	@Test
	void logsWhenAnyTenantHasAnOpenInvoicePastItsDueDate() {
		Instant now = Instant.parse("2026-01-01T00:00:00Z");
		UUID tenantId = UUID.randomUUID();
		Tenant tenant = mock(Tenant.class);
		when(tenant.getId()).thenReturn(tenantId);
		when(tenantRepository.findAllByStatus(TenantStatus.ACTIVE)).thenReturn(List.of(tenant));
		when(invoiceRepository.existsByStatusAndDueAtBefore(
				InvoiceStatus.OPEN, OffsetDateTime.ofInstant(now, ZoneOffset.UTC))).thenReturn(true);
		when(transactionTemplate.execute(any(TransactionCallback.class))).thenAnswer(invocation -> {
			TransactionCallback<Boolean> callback = invocation.getArgument(0);
			TransactionStatus status = new SimpleTransactionStatus();
			return callback.doInTransaction(status);
		});

		List<String> alerts = service.evaluateAt(now);

		assertTrue(alerts.contains("invoice.open.overdue"));
	}
}
