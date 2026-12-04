package com.chebh.billing.shared.observability;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;

import io.micrometer.core.instrument.MeterRegistry;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Service
public class BillingAlertService {

	private static final Logger LOGGER = LoggerFactory.getLogger(BillingAlertService.class);
	private static final Duration RENEWAL_STALE_AFTER = Duration.ofHours(2);
	private static final Duration WEBHOOK_WINDOW = Duration.ofMinutes(15);
	private static final Duration WEBHOOK_SUSTAINED_FOR = Duration.ofMinutes(15);
	private static final double WEBHOOK_FAILURE_THRESHOLD = 0.20;

	private final MeterRegistry meterRegistry;
	private final TenantRepository tenantRepository;
	private final InvoiceRepository invoiceRepository;
	private final TransactionTemplate transactionTemplate;
	private final Deque<WebhookOutcome> webhookOutcomes = new ArrayDeque<>();

	private volatile Instant lastRenewalCompletedAt = Instant.now();
	private Instant webhookFailureSince;
	private boolean renewalStaleAlertActive;
	private boolean webhookFailureAlertActive;
	private boolean overdueInvoiceAlertActive;

	public BillingAlertService(MeterRegistry meterRegistry, TenantRepository tenantRepository,
			InvoiceRepository invoiceRepository, TransactionTemplate transactionTemplate) {
		this.meterRegistry = meterRegistry;
		this.tenantRepository = tenantRepository;
		this.invoiceRepository = invoiceRepository;
		this.transactionTemplate = transactionTemplate;
	}

	public void renewalJobCompleted() {
		renewalJobCompleted(Instant.now());
	}

	void renewalJobCompleted(Instant completedAt) {
		lastRenewalCompletedAt = completedAt;
	}

	public synchronized void recordWebhookDeliveryResult(String result) {
		recordWebhookDeliveryResult(result, Instant.now());
	}

	synchronized void recordWebhookDeliveryResult(String result, Instant occurredAt) {
		if (!"success".equals(result) && !"failure".equals(result)) {
			throw new IllegalArgumentException("Webhook delivery result must be success or failure");
		}
		meterRegistry.counter("billing.webhook.delivery", "result", result).increment();
		webhookOutcomes.addLast(new WebhookOutcome(occurredAt, "failure".equals(result)));
		pruneWebhookOutcomes(occurredAt.minus(WEBHOOK_WINDOW));
	}

	@Scheduled(cron = "${billing.alerts.cron:0 * * * * *}")
	@SchedulerLock(name = "billingAlertEvaluation", lockAtMostFor = "PT55S")
	public void evaluateScheduledAlerts() {
		for (String alert : evaluateAt(Instant.now())) {
			LOGGER.warn("billing.alert {}", alert);
		}
	}

	synchronized List<String> evaluateAt(Instant now) {
		List<String> alerts = new ArrayList<>();

		boolean renewalIsStale = !lastRenewalCompletedAt.plus(RENEWAL_STALE_AFTER).isAfter(now);
		if (renewalIsStale && !renewalStaleAlertActive) {
			alerts.add("renewal.job.stale lastCompletedAt=" + lastRenewalCompletedAt);
			renewalStaleAlertActive = true;
		} else if (!renewalIsStale) {
			renewalStaleAlertActive = false;
		}

		evaluateWebhookFailureRate(now, alerts);

		boolean overdueInvoice = hasOverdueOpenInvoice(now);
		if (overdueInvoice && !overdueInvoiceAlertActive) {
			alerts.add("invoice.open.overdue");
			overdueInvoiceAlertActive = true;
		} else if (!overdueInvoice) {
			overdueInvoiceAlertActive = false;
		}

		return List.copyOf(alerts);
	}

	private void evaluateWebhookFailureRate(Instant now, List<String> alerts) {
		pruneWebhookOutcomes(now.minus(WEBHOOK_WINDOW));
		long failures = webhookOutcomes.stream().filter(WebhookOutcome::failed).count();
		int total = webhookOutcomes.size();
		boolean aboveThreshold = total > 0 && (double) failures / total > WEBHOOK_FAILURE_THRESHOLD;
		if (!aboveThreshold) {
			webhookFailureSince = null;
			webhookFailureAlertActive = false;
			return;
		}
		if (webhookFailureSince == null) {
			webhookFailureSince = now;
		}
		if (!webhookFailureAlertActive
				&& !webhookFailureSince.plus(WEBHOOK_SUSTAINED_FOR).isAfter(now)) {
			alerts.add("webhook.failure_ratio.over_threshold failures=" + failures + " total=" + total);
			webhookFailureAlertActive = true;
		}
	}

	private boolean hasOverdueOpenInvoice(Instant now) {
		OffsetDateTime dueBefore = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
		for (Tenant tenant : tenantRepository.findAllByStatus(TenantStatus.ACTIVE)) {
			try {
				TenantContext.setTenantId(tenant.getId());
				Boolean overdue = transactionTemplate.execute(status ->
						invoiceRepository.existsByStatusAndDueAtBefore(InvoiceStatus.OPEN, dueBefore));
				if (Boolean.TRUE.equals(overdue)) {
					return true;
				}
			} finally {
				TenantContext.clear();
			}
		}
		return false;
	}

	private void pruneWebhookOutcomes(Instant cutoff) {
		while (!webhookOutcomes.isEmpty() && webhookOutcomes.peekFirst().occurredAt().isBefore(cutoff)) {
			webhookOutcomes.removeFirst();
		}
	}

	private record WebhookOutcome(Instant occurredAt, boolean failed) {
	}
}
