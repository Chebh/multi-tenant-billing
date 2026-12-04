package com.chebh.billing.dunning.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.List;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;
import com.chebh.billing.payment.repository.PaymentAttemptRepository;
import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class DunningService {

	private static final List<Integer> RETRY_DAYS_FROM_FIRST_ATTEMPT = List.of(1, 3, 5, 7);
	private static final int MAX_ATTEMPTS = RETRY_DAYS_FROM_FIRST_ATTEMPT.size() + 1;

	private final InvoiceRepository invoiceRepository;
	private final PaymentAttemptRepository attemptRepository;
	private final SubscriptionRepository subscriptionRepository;
	private final PaymentService paymentService;
	private final WebhookEventPublisher webhookEventPublisher;
	private final Timer openInvoiceAge;

	public DunningService(InvoiceRepository invoiceRepository,
			PaymentAttemptRepository attemptRepository,
			SubscriptionRepository subscriptionRepository,
			PaymentService paymentService,
			WebhookEventPublisher webhookEventPublisher,
			MeterRegistry meterRegistry) {
		this.invoiceRepository = invoiceRepository;
		this.attemptRepository = attemptRepository;
		this.subscriptionRepository = subscriptionRepository;
		this.paymentService = paymentService;
		this.webhookEventPublisher = webhookEventPublisher;
		this.openInvoiceAge = Timer.builder("billing.invoice.open.age")
				.description("Age of invoices that are currently open or past due")
				.publishPercentileHistogram()
				.register(meterRegistry);
	}

	@Transactional
	public int processDueRetries() {
		return processDueRetries(OffsetDateTime.now(ZoneOffset.UTC));
	}

	int processDueRetries(OffsetDateTime now) {
		recordOpenInvoiceAges(now);
		int processed = 0;
		for (Invoice invoice : invoiceRepository.findAllByStatus(InvoiceStatus.PAST_DUE)) {
			List<PaymentAttempt> attempts = attemptRepository
					.findAllByInvoiceIdOrderByAttemptedAtDesc(invoice.getId());
			if (attempts.isEmpty() || attempts.get(0).getStatus() != PaymentStatus.FAILED) {
				continue;
			}
			if (attempts.size() >= MAX_ATTEMPTS) {
				markSubscriptionUnpaid(invoice);
				processed++;
				continue;
			}

			OffsetDateTime firstAttemptAt = attempts.get(attempts.size() - 1).getAttemptedAt();
			int retryDay = RETRY_DAYS_FROM_FIRST_ATTEMPT.get(attempts.size() - 1);
			OffsetDateTime lastAttemptAt = attempts.get(0).getAttemptedAt();
			if (!now.isBefore(firstAttemptAt.plusDays(retryDay))
					&& !now.isBefore(lastAttemptAt.plusDays(1))) {
				PaymentAttempt retry = paymentService.simulateScheduledPayment(invoice.getId());
				if (retry.getStatus() == PaymentStatus.FAILED
						&& attempts.size() + 1 >= MAX_ATTEMPTS) {
					markSubscriptionUnpaid(invoice);
				}
				processed++;
			}
		}
		return processed;
	}

	private void recordOpenInvoiceAges(OffsetDateTime now) {
		for (InvoiceStatus status : List.of(InvoiceStatus.OPEN, InvoiceStatus.PAST_DUE)) {
			for (Invoice invoice : invoiceRepository.findAllByStatus(status)) {
				if (invoice.getIssuedAt() == null) {
					continue;
				}
				Duration age = Duration.between(invoice.getIssuedAt(), now);
				if (!age.isNegative()) {
					openInvoiceAge.record(age);
				}
			}
		}
	}

	private void markSubscriptionUnpaid(Invoice invoice) {
		if (invoice.getSubscriptionId() == null) {
			return;
		}
		subscriptionRepository.findById(invoice.getSubscriptionId())
				.filter(subscription -> subscription.getStatus() != SubscriptionStatus.CANCELED
						&& subscription.getStatus() != SubscriptionStatus.UNPAID)
				.ifPresent(subscription -> {
					subscription.markUnpaid();
					webhookEventPublisher.enqueue(WebhookEventType.DUNNING_COMPLETED,
							"{\"invoice_id\":\"" + invoice.getId() + "\"}");
				});
	}
}
