package com.chebh.billing.payment.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;
import com.chebh.billing.payment.repository.PaymentAttemptRepository;
import com.chebh.billing.payment.web.dto.PaymentAttemptResponse;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class PaymentService {

	private static final Logger LOGGER = LoggerFactory.getLogger(PaymentService.class);

	private final InvoiceRepository invoiceRepository;
	private final PaymentAttemptRepository attemptRepository;
	private final SubscriptionRepository subscriptionRepository;
	private final PaymentSimulator paymentSimulator;
	private final WebhookEventPublisher webhookEventPublisher;
	private final IdempotencyService idempotencyService;
	private final AuditLogService auditLogService;
	private final MeterRegistry meterRegistry;

	public PaymentService(InvoiceRepository invoiceRepository, PaymentAttemptRepository attemptRepository,
			SubscriptionRepository subscriptionRepository, PaymentSimulator paymentSimulator,
			WebhookEventPublisher webhookEventPublisher, IdempotencyService idempotencyService,
			AuditLogService auditLogService, MeterRegistry meterRegistry) {
		this.invoiceRepository = invoiceRepository;
		this.attemptRepository = attemptRepository;
		this.subscriptionRepository = subscriptionRepository;
		this.paymentSimulator = paymentSimulator;
		this.webhookEventPublisher = webhookEventPublisher;
		this.idempotencyService = idempotencyService;
		this.auditLogService = auditLogService;
		this.meterRegistry = meterRegistry;
	}

	@Transactional
	public PaymentAttempt simulatePayment(UUID invoiceId, boolean succeed) {
		Invoice invoice = invoiceRepository.findById(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.INVOICE_NOT_FOUND, "Invoice not found"));
		if (invoice.getStatus() != InvoiceStatus.OPEN && invoice.getStatus() != InvoiceStatus.PAST_DUE) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Only open or past-due invoices can be paid");
		}
		if (invoice.getTotalMinor().signum() <= 0) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Zero-value and credit invoices do not require a payment attempt");
		}

		PaymentStatus status = paymentSimulator.simulate(succeed);
		meterRegistry.counter("billing.payment", "result",
				status == PaymentStatus.SUCCEEDED ? "success" : "failure").increment();
		PaymentAttempt attempt = attemptRepository.saveAndFlush(new PaymentAttempt(invoice.getId(),
				invoice.getTotalMinor(), invoice.getCurrency(), status,
				status == PaymentStatus.FAILED ? "Simulated payment failure" : null));
		auditLogService.record(status == PaymentStatus.SUCCEEDED ? "payment.succeeded" : "payment.failed",
				"payment_attempt", attempt.getId());
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		if (status == PaymentStatus.SUCCEEDED) {
			invoice.markPaid(now);
			applySuccessfulPayment(invoice);
			webhookEventPublisher.enqueue(WebhookEventType.INVOICE_PAID,
					"{\"invoice_id\":\"" + invoice.getId() + "\"}");
		} else {
			LOGGER.warn("billing.alert payment.failure invoiceId={}", invoice.getId());
			invoice.markPastDue();
			applyFailedPayment(invoice);
			webhookEventPublisher.enqueue(WebhookEventType.INVOICE_PAYMENT_FAILED,
					"{\"invoice_id\":\"" + invoice.getId() + "\"}");
			if (attemptRepository.countByInvoiceId(invoice.getId()) == 1) {
				webhookEventPublisher.enqueue(WebhookEventType.DUNNING_STARTED,
						"{\"invoice_id\":\"" + invoice.getId() + "\"}");
			}
		}
		return attempt;
	}

	@Transactional
	public PaymentAttemptResponse simulatePayment(UUID invoiceId, boolean succeed, String idempotencyKey) {
		String key = idempotencyService.normalizeKey(idempotencyKey);
		if (key == null) {
			return PaymentAttemptResponse.from(simulatePayment(invoiceId, succeed));
		}
		String operation = "payment_attempt";
		String request = invoiceId + ":" + succeed;
		var existingId = idempotencyService.reserveOrLoad(key, operation, request);
		if (existingId.isPresent()) {
			return idempotencyService.originalResponse(existingId.get(), PaymentAttemptResponse.class);
		}
		PaymentAttempt attempt = simulatePayment(invoiceId, succeed);
		PaymentAttemptResponse response = PaymentAttemptResponse.from(attempt);
		idempotencyService.complete(key, operation, attempt.getId(), null, response);
		return response;
	}

	@Transactional
	public PaymentAttemptResponse retryPayment(UUID invoiceId, String idempotencyKey) {
		String key = idempotencyService.normalizeKey(idempotencyKey);
		if (key == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key is required for this operation");
		}
		String operation = "invoice_retry_payment";
		var existing = idempotencyService.reserveOrLoad(key, operation, invoiceId.toString());
		if (existing.isPresent()) {
			return idempotencyService.originalResponse(existing.get(), PaymentAttemptResponse.class);
		}
		PaymentAttempt attempt = simulatePayment(invoiceId, paymentSimulator.scheduledPaymentSucceeds());
		PaymentAttemptResponse response = PaymentAttemptResponse.from(attempt);
		idempotencyService.complete(key, operation, attempt.getId(), invoiceId, response);
		return response;
	}

	@Transactional
	public PaymentAttempt simulateScheduledPayment(UUID invoiceId) {
		return simulatePayment(invoiceId, paymentSimulator.scheduledPaymentSucceeds());
	}

	@Transactional(readOnly = true)
	public List<PaymentAttempt> listAttempts(UUID invoiceId) {
		return attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoiceId);
	}

	private void applySuccessfulPayment(Invoice invoice) {
		if (invoice.getSubscriptionId() == null) {
			return;
		}
		subscriptionRepository.findById(invoice.getSubscriptionId())
				.filter(subscription -> subscription.getStatus() != SubscriptionStatus.CANCELED)
				.ifPresent(Subscription::markActive);
	}

	private void applyFailedPayment(Invoice invoice) {
		if (invoice.getSubscriptionId() == null) {
			return;
		}
		subscriptionRepository.findById(invoice.getSubscriptionId())
				.filter(subscription -> subscription.getStatus() != SubscriptionStatus.CANCELED)
				.ifPresent(Subscription::markPastDue);
	}
}
